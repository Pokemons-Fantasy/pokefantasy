package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.commands.schedule.RoundRobinScheduler;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

/**
 * Liga express: torneo a una vuelta que se juega un fin de semana ({@link ExpressWeekend}). El mercado está abierto
 * desde que acaba el draft hasta el domingo 23:59; lo que entra en un equipo se bloquea hasta el próximo partido de
 * su dueño, y las alineaciones reveladas protegen a sus Pokémon hasta el resultado o durante {@link #PROTECTION}.
 * Una instancia por liga: la crea {@link LeagueFormatRulesResolver} con su finde.
 */
public class ExpressRules implements LeagueFormatRules {

    /** Lo que dura la protección de una alineación revelada sin resultado (un Bo3 dura ~45 min). */
    static final Duration PROTECTION = Duration.ofHours(2);

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private final ExpressWeekend weekend;
    private final Clock clock;

    public ExpressRules(ExpressWeekend weekend, Clock clock) {
        this.weekend = weekend;
        this.clock = clock;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    @Override
    public List<Jornada> generateSchedule(List<String> players, LeagueSettings settings) {
        return RoundRobinScheduler.generateSingleLeg(players);
    }

    /** El draft completado ya lo exige quien abre el mercado. */
    @Override
    public boolean isMarketOpen(ScheduleEntity schedule, LeagueSettings settings, MarketWindow window) {
        return now().isBefore(weekend.end());
    }

    @Override
    public Optional<LocalDateTime> marketDeadline(Jornada jornada, LeagueSettings settings, MarketWindow window) {
        return Optional.of(weekend.lastMinute());
    }

    /** Bloqueado hasta que su nuevo dueño tenga un partido jugado más que ahora. */
    @Override
    public void lockOnEntry(DraftPick pick, ScheduleEntity schedule) {
        pick.setLockedUntilMatchesPlayed(played(schedule, pick.getUsername()) + 1);
        pick.setLockedThroughJornada(null);
        pick.setLockedUntil(null);
    }

    @Override
    public boolean isLocked(DraftPick pick, ScheduleEntity schedule) {
        Integer until = pick.getLockedUntilMatchesPlayed();
        return (until != null && played(schedule, pick.getUsername()) < until) || protection(pick, schedule).isPresent();
    }

    @Override
    public String lockedMessage(DraftPick pick, ScheduleEntity schedule) {
        return protection(pick, schedule)
                .map(until -> "'" + pick.getPokemonName() + "' está en una alineación revelada: no se puede mover "
                        + "hasta que haya resultado (o hasta las " + HOUR.format(until.atZone(LEAGUE_ZONE)) + ").")
                .orElseGet(() -> "'" + pick.getPokemonName() + "' está bloqueado hasta que " + pick.getUsername()
                        + " juegue su próximo partido.");
    }

    /**
     * Cualquier partido pendiente hasta que acaba el torneo. Revelar (declarar con la del rival ya enviada) solo desde
     * el sábado 00:00, y quien revela no puede tener (ni su rival) otro partido revelado y protegido: así nadie blinda
     * a la vez más de un equipo.
     */
    @Override
    public void requireLineupOpen(ScheduleEntity schedule, Jornada jornada, Match match, LeagueSettings settings,
                                  String username) {
        if (match.getStatus() != MatchStatus.PENDING) {
            throw new IllegalStateException("Solo se puede declarar la alineación de un partido pendiente.");
        }
        if (!now().isBefore(weekend.end())) {
            throw new IllegalStateException("El torneo ha terminado.");
        }
        boolean isPlayer1 = username.equals(match.getPlayer1());
        MatchLineup own = isPlayer1 ? match.getPlayer1Lineup() : match.getPlayer2Lineup();
        MatchLineup rivals = isPlayer1 ? match.getPlayer2Lineup() : match.getPlayer1Lineup();
        if (own != null || rivals == null) {
            return;
        }
        String rival = isPlayer1 ? match.getPlayer2() : match.getPlayer1();
        // Revelar antes del torneo gastaría la protección antes de poder jugar y dejaría la alineación a la vista.
        if (now().isBefore(weekend.start())) {
            throw new IllegalStateException(rival + " ya ha declarado: las alineaciones se revelan desde el sábado a "
                    + "las 00:00, declara la tuya cuando empiece el torneo.");
        }
        if (hasOtherProtectedReveal(schedule, match, username)) {
            throw new IllegalStateException(
                    "Ya tienes otro partido con las alineaciones reveladas y sin resultado: juégalo antes.");
        }
        if (hasOtherProtectedReveal(schedule, match, rival)) {
            throw new IllegalStateException(rival
                    + " tiene otro partido con las alineaciones reveladas y sin resultado: espera a que lo juegue.");
        }
    }

    @Override
    public boolean isLineupOpen(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings) {
        return now().isBefore(weekend.end());
    }

    @Override
    public boolean isLineupPending(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings) {
        return false;
    }

    /** Se declara desde que hay calendario: no hay apertura que enseñar. */
    @Override
    public Optional<LocalDateTime> lineupOpensAt(Jornada jornada, LeagueSettings settings) {
        return Optional.empty();
    }

    /** Durante el plazo de replays, los partidos revelados sin resultado (pocos: apenas llamadas a Showdown). */
    @Override
    public List<Match> autoImportCandidates(ScheduleEntity schedule, LeagueSettings settings) {
        LocalDateTime now = now();
        if (now.isBefore(weekend.start()) || !now.isBefore(weekend.replaysUntil())) {
            return List.of();
        }
        return matches(schedule)
                .filter(m -> m.getStatus() == MatchStatus.PENDING && m.lineupsRevealed())
                .toList();
    }

    /** Del sábado 00:00 al lunes 23:59; en Bo1 cuenta la primera partida subida tras revelar. */
    @Override
    public ReplayWindow replayWindow(Jornada jornada, Match match, LeagueSettings settings) {
        Instant revealedAt = match.revealedAt();
        return new ReplayWindow(epoch(weekend.start()), epoch(weekend.replaysUntil()),
                revealedAt != null ? revealedAt.getEpochSecond() : null);
    }

    @Override
    public Optional<Instant> protectedUntil(Match match) {
        Instant revealedAt = match.revealedAt();
        if (revealedAt == null || match.getStatus() != MatchStatus.PENDING) {
            return Optional.empty();
        }
        Instant until = revealedAt.plus(PROTECTION);
        return until.isAfter(clock.instant()) ? Optional.of(until) : Optional.empty();
    }

    @Override
    public boolean isShiftable(ScheduleEntity schedule, Jornada jornada) {
        return false;
    }

    @Override
    public boolean hasSeasonStarted(ScheduleEntity schedule, LeagueSettings settings) {
        return !now().isBefore(weekend.start());
    }

    /** Partidos con resultado de {@code username}. */
    private static int played(ScheduleEntity schedule, String username) {
        return (int) matches(schedule)
                .filter(m -> m.getStatus() == MatchStatus.COMPLETED)
                .filter(m -> username.equals(m.getPlayer1()) || username.equals(m.getPlayer2()))
                .count();
    }

    /** Fin de la protección de {@code pick}: está en la alineación de su dueño en un partido revelado y protegido. */
    private Optional<Instant> protection(DraftPick pick, ScheduleEntity schedule) {
        return matches(schedule)
                .filter(m -> containsPick(ownLineup(m, pick.getUsername()), pick.getPokemonName()))
                .map(this::protectedUntil)
                .flatMap(Optional::stream)
                .max(Instant::compareTo);
    }

    private boolean hasOtherProtectedReveal(ScheduleEntity schedule, Match match, String username) {
        return matches(schedule)
                .filter(m -> !Objects.equals(m.getId(), match.getId()))
                .filter(m -> username.equals(m.getPlayer1()) || username.equals(m.getPlayer2()))
                .anyMatch(m -> protectedUntil(m).isPresent());
    }

    private static MatchLineup ownLineup(Match match, String username) {
        if (username.equals(match.getPlayer1())) return match.getPlayer1Lineup();
        if (username.equals(match.getPlayer2())) return match.getPlayer2Lineup();
        return null;
    }

    private static boolean containsPick(MatchLineup lineup, String pokemonName) {
        return lineup != null && lineup.getPokemonNames() != null
                && lineup.getPokemonNames().stream().anyMatch(pokemonName::equalsIgnoreCase);
    }

    private static Stream<Match> matches(ScheduleEntity schedule) {
        if (schedule == null || schedule.getJornadas() == null) {
            return Stream.empty();
        }
        return schedule.getJornadas().stream()
                .filter(j -> j.getMatches() != null)
                .flatMap(j -> j.getMatches().stream());
    }

    private static long epoch(LocalDateTime madrid) {
        return madrid.atZone(LEAGUE_ZONE).toEpochSecond();
    }
}

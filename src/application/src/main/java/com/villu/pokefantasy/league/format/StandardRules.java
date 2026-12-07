package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.commands.schedule.RoundRobinScheduler;
import com.villu.pokefantasy.commands.schedule.replay.ReplayCandidates;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

/**
 * Formato normal: temporada semanal a ida y vuelta, ventanas de robo y swap por jornada
 * ({@link JornadaWindowService}, ADR-003) y bloqueo hasta fin de jornada (ADR-020).
 */
@Service
public class StandardRules implements LeagueFormatRules {

    private static final DateTimeFormatter OPENS_AT = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private final JornadaWindowService windows;

    public StandardRules(JornadaWindowService windows) {
        this.windows = windows;
    }

    @Override
    public List<Jornada> generateSchedule(List<String> players, LeagueSettings settings) {
        String date = settings != null ? settings.getSeasonStartDate() : null;
        return RoundRobinScheduler.generate(players, date != null ? LocalDate.parse(date) : null);
    }

    @Override
    public boolean isMarketOpen(ScheduleEntity schedule, LeagueSettings settings, MarketWindow window) {
        return window == MarketWindow.STEAL
                ? windows.isStealWindowOpen(schedule, settings)
                : windows.isSwapWindowOpen(schedule, settings);
    }

    @Override
    public Optional<LocalDateTime> marketDeadline(Jornada jornada, LeagueSettings settings, MarketWindow window) {
        if (jornada.getStartDate() == null) {
            return Optional.empty();
        }
        return Optional.of(window == MarketWindow.STEAL
                ? windows.getStealDeadline(jornada.getStartDate(), settings)
                : windows.getSwapDeadline(jornada.getStartDate(), settings));
    }

    /** Bloqueado hasta que la jornada activa tenga todos sus resultados. */
    @Override
    public void lockOnEntry(DraftPick pick, ScheduleEntity schedule) {
        int jornada = windows.getActiveJornada(schedule)
                .map(Jornada::getRoundNumber)
                .orElseThrow(() -> new IllegalStateException("La temporada ha terminado"));
        pick.setLockedThroughJornada(jornada);
        pick.setLockedUntil(null);
    }

    /** Bloqueado mientras la jornada en la que entró al equipo tenga algún resultado pendiente. */
    @Override
    public boolean isLocked(DraftPick pick, ScheduleEntity schedule) {
        Integer jornada = pick.getLockedThroughJornada();
        return jornada != null && !windows.isJornadaCompleted(schedule, jornada);
    }

    @Override
    public String lockedMessage(DraftPick pick, ScheduleEntity schedule) {
        return "'" + pick.getPokemonName() + "' está bloqueado hasta que termine la jornada "
                + pick.getLockedThroughJornada() + ".";
    }

    /** Partido pendiente de la jornada activa, con fechas y con su mercado ya cerrado (equipo congelado). */
    @Override
    public void requireLineupOpen(ScheduleEntity schedule, Jornada jornada, Match match, LeagueSettings settings,
                                  String username) {
        boolean active = windows.getActiveJornada(schedule)
                .map(a -> a.getRoundNumber() == jornada.getRoundNumber())
                .orElse(false);
        if (match.getStatus() != MatchStatus.PENDING || !active) {
            throw new IllegalStateException(
                    "Solo se puede declarar la alineación de un partido pendiente de la jornada actual.");
        }
        if (jornada.getStartDate() == null) {
            throw new IllegalStateException("La alineación se declara con las fechas de la temporada configuradas.");
        }
        if (!windows.isLineupPeriodOpen(schedule, jornada, settings)) {
            String opensAt = windows.lineupOpensAt(jornada, settings).orElseThrow().format(OPENS_AT);
            throw new IllegalStateException(
                    "La alineación se puede declarar desde el cierre del mercado (" + opensAt + ").");
        }
    }

    @Override
    public boolean isLineupOpen(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings) {
        return windows.isLineupPeriodOpen(schedule, jornada, settings);
    }

    @Override
    public boolean isLineupPending(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings) {
        return windows.isLineupPeriodPending(schedule, jornada, settings);
    }

    @Override
    public Optional<LocalDateTime> lineupOpensAt(Jornada jornada, LeagueSettings settings) {
        return windows.lineupOpensAt(jornada, settings);
    }

    /**
     * Pendientes de la jornada activa con su mercado ya cerrado. Sin fecha no hay semana que acote los replays (un
     * amistoso antiguo valdría): esas, solo a mano.
     */
    @Override
    public List<Match> autoImportCandidates(ScheduleEntity schedule, LeagueSettings settings) {
        Jornada jornada = windows.getActiveJornada(schedule).orElse(null);
        if (jornada == null || !windows.isLineupPeriodOpen(schedule, jornada, settings)) {
            return List.of();
        }
        return jornada.getMatches().stream().filter(m -> m.getStatus() != MatchStatus.COMPLETED).toList();
    }

    /** Desde el lunes 00:00 de la semana de la jornada; en Bo1 cuenta lo subido tras el cierre del mercado. */
    @Override
    public ReplayWindow replayWindow(Jornada jornada, Match match, LeagueSettings settings) {
        Long fromEpoch = jornada.getStartDate() == null ? null
                : LocalDate.parse(jornada.getStartDate()).with(DayOfWeek.MONDAY)
                        .atStartOfDay(LEAGUE_ZONE).toEpochSecond();
        Long marketClosedEpoch = windows.lineupOpensAt(jornada, settings)
                .map(t -> t.atZone(LEAGUE_ZONE).toEpochSecond()).orElse(null);
        Long untilEpoch = fromEpoch == null ? null : fromEpoch + ReplayCandidates.WEEK_SECONDS;
        return new ReplayWindow(fromEpoch, untilEpoch, marketClosedEpoch);
    }

    /** Las alineaciones se declaran con el mercado cerrado: no hay nada que proteger. */
    @Override
    public Optional<Instant> protectedUntil(Match match) {
        return Optional.empty();
    }

    @Override
    public boolean isShiftable(ScheduleEntity schedule, Jornada jornada) {
        return windows.isShiftable(schedule, jornada);
    }

    @Override
    public boolean hasSeasonStarted(ScheduleEntity schedule, LeagueSettings settings) {
        return windows.hasSeasonStarted(schedule, settings);
    }
}

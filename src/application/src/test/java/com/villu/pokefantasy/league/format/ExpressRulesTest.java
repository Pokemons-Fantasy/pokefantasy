package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExpressRulesTest {

    private static final ExpressWeekend WEEKEND = ExpressWeekend.of("2026-12-12");
    private static final LocalDateTime FRIDAY = LocalDateTime.of(2026, 12, 11, 20, 0);
    private static final LocalDateTime SATURDAY_10 = LocalDateTime.of(2026, 12, 12, 10, 0);
    private static final LocalDateTime SUNDAY_2359 = LocalDateTime.of(2026, 12, 13, 23, 59);
    private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 12, 14, 0, 0);

    private static ExpressRules rulesAt(LocalDateTime madridNow) {
        return new ExpressRules(WEEKEND, Clock.fixed(madridNow.atZone(LEAGUE_ZONE).toInstant(), LEAGUE_ZONE));
    }

    private static Instant madrid(LocalDateTime time) {
        return time.atZone(LEAGUE_ZONE).toInstant();
    }

    /** ash-misty, brock-gary | ash-brock, misty-gary | ash-gary, misty-brock. */
    private static ScheduleEntity schedule() {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId("league-1");
        schedule.setJornadas(new ArrayList<>(List.of(
                new Jornada(1, new ArrayList<>(List.of(match("m1", "ash", "misty"), match("m2", "brock", "gary"))), null),
                new Jornada(2, new ArrayList<>(List.of(match("m3", "ash", "brock"), match("m4", "misty", "gary"))), null),
                new Jornada(3, new ArrayList<>(List.of(match("m5", "ash", "gary"), match("m6", "misty", "brock"))), null))));
        return schedule;
    }

    private static Match match(String id, String p1, String p2) {
        return new Match(id, p1, p2, null, MatchStatus.PENDING);
    }

    private static Match find(ScheduleEntity schedule, String id) {
        return schedule.getJornadas().stream().flatMap(j -> j.getMatches().stream())
                .filter(m -> m.getId().equals(id)).findFirst().orElseThrow();
    }

    private static void complete(ScheduleEntity schedule, String id) {
        Match m = find(schedule, id);
        m.setStatus(MatchStatus.COMPLETED);
        m.setWinnerUsername(m.getPlayer1());
    }

    private static MatchLineup lineup(LocalDateTime submittedAt, String... names) {
        return new MatchLineup(List.of(names), null, List.of(), madrid(submittedAt));
    }

    /** Las dos alineaciones de {@code id}, enviadas a {@code at}; la de player1 lleva {@code p1Names}. */
    private static Match reveal(ScheduleEntity schedule, String id, LocalDateTime at, String... p1Names) {
        Match m = find(schedule, id);
        m.setPlayer1Lineup(lineup(at, p1Names));
        m.setPlayer2Lineup(lineup(at, "Onix"));
        return m;
    }

    private static DraftPick pick(String owner, String name) {
        DraftPick pick = new DraftPick();
        pick.setUsername(owner);
        pick.setPokemonName(name);
        return pick;
    }

    private static Jornada jornada1(ScheduleEntity schedule) {
        return schedule.getJornadas().getFirst();
    }

    // ── calendario y mercado ────────────────────────────────────────────────

    @Test
    void generateSchedule_unaVuelta() {
        List<Jornada> jornadas = rulesAt(FRIDAY).generateSchedule(List.of("a", "b", "c", "d"), null);
        assertThat(jornadas).hasSize(3);
        assertThat(jornadas).allMatch(j -> j.getStartDate() == null);
    }

    @Test
    void isMarketOpen_hastaElDomingo2359() {
        ScheduleEntity schedule = schedule();
        assertThat(rulesAt(FRIDAY).isMarketOpen(schedule, null, MarketWindow.STEAL)).isTrue();
        assertThat(rulesAt(SUNDAY_2359).isMarketOpen(schedule, null, MarketWindow.SWAP)).isTrue();
        assertThat(rulesAt(MONDAY).isMarketOpen(schedule, null, MarketWindow.STEAL)).isFalse();
        assertThat(rulesAt(MONDAY).isMarketOpen(schedule, null, MarketWindow.SWAP)).isFalse();
    }

    @Test
    void marketDeadline_domingo2359() {
        assertThat(rulesAt(FRIDAY).marketDeadline(jornada1(schedule()), null, MarketWindow.STEAL)).contains(SUNDAY_2359);
    }

    // ── bloqueo ──────────────────────────────────────────────────────────────

    @Test
    void lockOnEntry_bloqueaHastaElProximoPartido() {
        ScheduleEntity schedule = schedule();
        complete(schedule, "m1");
        ExpressRules rules = rulesAt(SATURDAY_10);
        DraftPick pick = pick("ash", "Pikachu");
        pick.setLockedThroughJornada(3);
        pick.setLockedUntil(Instant.now());

        rules.lockOnEntry(pick, schedule);

        assertThat(pick.getLockedUntilMatchesPlayed()).isEqualTo(2);
        assertThat(pick.getLockedThroughJornada()).isNull();
        assertThat(pick.getLockedUntil()).isNull();
        assertThat(rules.isLocked(pick, schedule)).isTrue();

        complete(schedule, "m3");
        assertThat(rules.isLocked(pick, schedule)).isFalse();
    }

    @Test
    void isLocked_dueñoSinPartidosPendientes_bloqueado() {
        ScheduleEntity schedule = schedule();
        complete(schedule, "m1");
        complete(schedule, "m3");
        complete(schedule, "m5");
        ExpressRules rules = rulesAt(SUNDAY_2359);
        DraftPick pick = pick("ash", "Pikachu");

        rules.lockOnEntry(pick, schedule);

        assertThat(pick.getLockedUntilMatchesPlayed()).isEqualTo(4);
        assertThat(rules.isLocked(pick, schedule)).isTrue();
    }

    @Test
    void lockedMessage_bloqueoPorPartido() {
        DraftPick pick = pick("ash", "Pikachu");
        pick.setLockedUntilMatchesPlayed(1);
        assertThat(rulesAt(SATURDAY_10).lockedMessage(pick, schedule()))
                .isEqualTo("'Pikachu' está bloqueado hasta que ash juegue su próximo partido.");
    }

    // ── protección de alineaciones reveladas ─────────────────────────────────

    @Test
    void isLocked_enAlineacionRevelada_protegidoMenosDe2h() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10, "Pikachu", "Lapras");
        DraftPick pick = pick("ash", "pikachu");

        ExpressRules before = rulesAt(SATURDAY_10.plusMinutes(119));
        assertThat(before.isLocked(pick, schedule)).isTrue();
        assertThat(before.lockedMessage(pick, schedule)).isEqualTo(
                "'pikachu' está en una alineación revelada: no se puede mover hasta que haya resultado (o hasta las 12:00).");
        assertThat(before.protectedUntil(find(schedule, "m1"))).contains(madrid(SATURDAY_10.plusHours(2)));

        ExpressRules after = rulesAt(SATURDAY_10.plusHours(2));
        assertThat(after.isLocked(pick, schedule)).isFalse();
        assertThat(after.protectedUntil(find(schedule, "m1"))).isEmpty();
    }

    @Test
    void isLocked_protegeSoloAlDueñoDeLaAlineacion() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10, "Pikachu");
        assertThat(rulesAt(SATURDAY_10).isLocked(pick("misty", "Pikachu"), schedule)).isFalse();
        assertThat(rulesAt(SATURDAY_10).isLocked(pick("ash", "Lapras"), schedule)).isFalse();
    }

    @Test
    void isLocked_soloUnaDeclarada_noProtege() {
        ScheduleEntity schedule = schedule();
        find(schedule, "m1").setPlayer1Lineup(lineup(SATURDAY_10, "Pikachu"));
        assertThat(rulesAt(SATURDAY_10).isLocked(pick("ash", "Pikachu"), schedule)).isFalse();
        assertThat(rulesAt(SATURDAY_10).protectedUntil(find(schedule, "m1"))).isEmpty();
    }

    @Test
    void isLocked_partidoConResultado_noProtege() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10, "Pikachu");
        complete(schedule, "m1");
        assertThat(rulesAt(SATURDAY_10.plusMinutes(30)).isLocked(pick("ash", "Pikachu"), schedule)).isFalse();
    }

    // ── alineación ───────────────────────────────────────────────────────────

    @Test
    void requireLineupOpen_ordenDeMensajes() {
        ScheduleEntity schedule = schedule();
        complete(schedule, "m1");
        Match played = find(schedule, "m1");
        assertThatThrownBy(() -> rulesAt(SATURDAY_10).requireLineupOpen(schedule, jornada1(schedule), played, null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Solo se puede declarar la alineación de un partido pendiente.");

        Match pending = find(schedule, "m2");
        assertThatThrownBy(() -> rulesAt(MONDAY).requireLineupOpen(schedule, jornada1(schedule), pending, null, "brock"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("El torneo ha terminado.");
    }

    @Test
    void requireLineupOpen_antesDelFinde_ok() {
        ScheduleEntity schedule = schedule();
        assertThatCode(() -> rulesAt(FRIDAY).requireLineupOpen(schedule, jornada1(schedule), find(schedule, "m1"), null, "ash"))
                .doesNotThrowAnyException();
    }

    /** Revelar antes del torneo gastaría la protección (2 h) antes de poder jugar y dejaría la alineación a la vista. */
    @Test
    void requireLineupOpen_revelarAntesDelFinde_409() {
        ScheduleEntity schedule = schedule();
        Match ashVsMisty = find(schedule, "m1");
        ashVsMisty.setPlayer2Lineup(lineup(FRIDAY.minusHours(1), "Starmie"));   // misty ya declaró: ash revelaría
        assertThatThrownBy(() -> rulesAt(FRIDAY).requireLineupOpen(schedule, jornada1(schedule), ashVsMisty, null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("misty ya ha declarado: las alineaciones se revelan desde el sábado a las 00:00, "
                        + "declara la tuya cuando empiece el torneo.");

        assertThatCode(() -> rulesAt(LocalDateTime.of(2026, 12, 12, 0, 0))
                .requireLineupOpen(schedule, jornada1(schedule), ashVsMisty, null, "ash"))
                .doesNotThrowAnyException();
    }

    @Test
    void requireLineupOpen_otroReveladoProtegido_409() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10, "Pikachu");             // ash y misty con un revelado protegido
        Match ashVsBrock = find(schedule, "m3");
        ashVsBrock.setPlayer2Lineup(lineup(SATURDAY_10, "Onix"));     // brock ya declaró: si ash declara, revela
        assertThatThrownBy(() -> rulesAt(SATURDAY_10.plusMinutes(30))
                .requireLineupOpen(schedule, schedule.getJornadas().get(1), ashVsBrock, null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ya tienes otro partido con las alineaciones reveladas y sin resultado: juégalo antes.");

        Match mistyVsGary = find(schedule, "m4");
        mistyVsGary.setPlayer1Lineup(lineup(SATURDAY_10, "Starmie")); // misty declaró: si gary declara, revela
        assertThatThrownBy(() -> rulesAt(SATURDAY_10.plusMinutes(30))
                .requireLineupOpen(schedule, schedule.getJornadas().get(1), mistyVsGary, null, "gary"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("misty tiene otro partido con las alineaciones reveladas y sin resultado: espera a que lo juegue.");
    }

    @Test
    void requireLineupOpen_otroReveladoCaducado_ok() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10, "Pikachu");
        Match ashVsBrock = find(schedule, "m3");
        ashVsBrock.setPlayer2Lineup(lineup(SATURDAY_10, "Onix"));
        assertThatCode(() -> rulesAt(SATURDAY_10.plusHours(2))
                .requireLineupOpen(schedule, schedule.getJornadas().get(1), ashVsBrock, null, "ash"))
                .doesNotThrowAnyException();
    }

    @Test
    void requireLineupOpen_noRevela_sinLimite() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10, "Pikachu");
        assertThatCode(() -> rulesAt(SATURDAY_10.plusMinutes(30))
                .requireLineupOpen(schedule, schedule.getJornadas().get(1), find(schedule, "m3"), null, "ash"))
                .doesNotThrowAnyException();
    }

    @Test
    void lineupBlockedReason_revelarAntesDelFinde_motivo() {
        ScheduleEntity schedule = schedule();
        Match ashVsMisty = find(schedule, "m1");
        ashVsMisty.setPlayer2Lineup(lineup(FRIDAY.minusHours(1), "Starmie"));
        assertThat(rulesAt(FRIDAY).lineupBlockedReason(schedule, jornada1(schedule), ashVsMisty, null, "ash"))
                .contains("misty ya ha declarado: las alineaciones se revelan desde el sábado a las 00:00, "
                        + "declara la tuya cuando empiece el torneo.");
    }

    @Test
    void lineupBlockedReason_cambiarLaPropiaAntesDelFinde_vacio() {
        ScheduleEntity schedule = schedule();
        Match ashVsMisty = find(schedule, "m1");
        ashVsMisty.setPlayer1Lineup(lineup(FRIDAY.minusHours(1), "Pikachu"));
        assertThat(rulesAt(FRIDAY).lineupBlockedReason(schedule, jornada1(schedule), ashVsMisty, null, "ash"))
                .isEmpty();
    }

    @Test
    void lineupBlockedReason_otroReveladoProtegido_motivo() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m1", SATURDAY_10.minusMinutes(30), "Pikachu");
        Match ashVsBrock = find(schedule, "m3");
        ashVsBrock.setPlayer2Lineup(lineup(SATURDAY_10.minusMinutes(30), "Onix"));
        assertThat(rulesAt(SATURDAY_10)
                .lineupBlockedReason(schedule, schedule.getJornadas().get(1), ashVsBrock, null, "ash"))
                .contains("Ya tienes otro partido con las alineaciones reveladas y sin resultado: juégalo antes.");
    }

    @Test
    void lineupBlockedReason_sabado_vacio() {
        ScheduleEntity schedule = schedule();
        Match ashVsMisty = find(schedule, "m1");
        ashVsMisty.setPlayer2Lineup(lineup(FRIDAY, "Starmie"));
        assertThat(rulesAt(LocalDateTime.of(2026, 12, 12, 0, 0))
                .lineupBlockedReason(schedule, jornada1(schedule), ashVsMisty, null, "ash"))
                .isEmpty();
    }

    @Test
    void isLineupOpen_hastaElDomingo2359() {
        ScheduleEntity schedule = schedule();
        assertThat(rulesAt(FRIDAY).isLineupOpen(schedule, jornada1(schedule), null)).isTrue();
        assertThat(rulesAt(MONDAY).isLineupOpen(schedule, jornada1(schedule), null)).isFalse();
        assertThat(rulesAt(FRIDAY).isLineupPending(schedule, jornada1(schedule), null)).isFalse();
    }

    @Test
    void lineupOpensAt_vacio() {
        assertThat(rulesAt(FRIDAY).lineupOpensAt(jornada1(schedule()), null)).isEmpty();
    }

    // ── import de replays ────────────────────────────────────────────────────

    @Test
    void autoImportCandidates_soloReveladosEnElFinde() {
        ScheduleEntity schedule = schedule();
        reveal(schedule, "m3", SATURDAY_10, "Pikachu");
        reveal(schedule, "m1", SATURDAY_10, "Lapras");
        complete(schedule, "m1");
        find(schedule, "m2").setPlayer1Lineup(lineup(SATURDAY_10, "Geodude"));

        assertThat(rulesAt(SATURDAY_10).autoImportCandidates(schedule, null)).extracting(Match::getId).containsExactly("m3");
        assertThat(rulesAt(LocalDateTime.of(2026, 12, 14, 23, 0)).autoImportCandidates(schedule, null))
                .extracting(Match::getId).containsExactly("m3");
        assertThat(rulesAt(LocalDateTime.of(2026, 12, 15, 0, 0)).autoImportCandidates(schedule, null)).isEmpty();
        assertThat(rulesAt(FRIDAY).autoImportCandidates(schedule, null)).isEmpty();
    }

    @Test
    void replayWindow_bo1CuentaDesdeElRevelado() {
        ScheduleEntity schedule = schedule();
        Match match = reveal(schedule, "m1", SATURDAY_10, "Pikachu");

        ReplayWindow window = rulesAt(SATURDAY_10).replayWindow(jornada1(schedule), match, null);

        assertThat(window.fromEpoch()).isEqualTo(madrid(WEEKEND.start()).getEpochSecond());
        assertThat(window.untilEpoch()).isEqualTo(madrid(WEEKEND.replaysUntil()).getEpochSecond());
        assertThat(window.marketClosedEpoch()).isEqualTo(madrid(SATURDAY_10).getEpochSecond());
        assertThat(rulesAt(SATURDAY_10).replayWindow(jornada1(schedule), find(schedule, "m2"), null).marketClosedEpoch())
                .isNull();
    }

    // ── temporada ────────────────────────────────────────────────────────────

    @Test
    void isShiftable_false() {
        ScheduleEntity schedule = schedule();
        assertThat(rulesAt(FRIDAY).isShiftable(schedule, jornada1(schedule))).isFalse();
    }

    @Test
    void hasSeasonStarted_desdeElSabado() {
        assertThat(rulesAt(FRIDAY).hasSeasonStarted(schedule(), null)).isFalse();
        assertThat(rulesAt(WEEKEND.start()).hasSeasonStarted(schedule(), null)).isTrue();
    }
}

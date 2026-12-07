package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.commands.schedule.WindowClock;
import com.villu.pokefantasy.commands.schedule.replay.ReplayCandidates;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StandardRulesTest {

    /** Sábado. Cierres por defecto de su semana: robos jueves 04/06 23:59, swap viernes 05/06 16:00. */
    private static final String START = "2026-06-06";
    private static final LocalDateTime WEDNESDAY = LocalDateTime.of(2026, 6, 3, 10, 0);
    private static final LocalDateTime SATURDAY = LocalDateTime.of(2026, 6, 6, 10, 0);

    private static StandardRules at(LocalDateTime now) {
        return new StandardRules(WindowClock.at(now));
    }

    private static StandardRules rules() {
        return at(WEDNESDAY);
    }

    private static Jornada jornada(int round, String startDate, MatchStatus... statuses) {
        List<Match> matches = new ArrayList<>();
        for (int i = 0; i < statuses.length; i++) {
            matches.add(new Match("m" + round + i, "ash", "brock",
                    statuses[i] == MatchStatus.COMPLETED ? "ash" : null, statuses[i]));
        }
        return new Jornada(round, matches, startDate);
    }

    private static Jornada jornada(int round, MatchStatus... statuses) {
        return jornada(round, null, statuses);
    }

    private static ScheduleEntity schedule(Jornada... jornadas) {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(jornadas)));
        return schedule;
    }

    private static DraftPick lockedThrough(Integer jornada) {
        DraftPick pick = new DraftPick();
        pick.setUsername("ash");
        pick.setPokemonName("Lapras");
        pick.setLockedThroughJornada(jornada);
        return pick;
    }

    private static LeagueSettings withStart(String date) {
        LeagueSettings settings = new LeagueSettings();
        settings.setSeasonStartDate(date);
        return settings;
    }

    // ── calendario ──────────────────────────────────────────────────────────

    @Test
    void generateSchedule_conFecha_jornadasSemanales() {
        List<Jornada> jornadas = rules().generateSchedule(List.of("a", "b", "c", "d"), withStart(START));
        assertThat(jornadas).hasSize(6);
        assertThat(jornadas.get(0).getStartDate()).isEqualTo("2026-06-06");
        assertThat(jornadas.get(1).getStartDate()).isEqualTo("2026-06-13");
    }

    @Test
    void generateSchedule_sinAjustes_sinFechas() {
        assertThat(rules().generateSchedule(List.of("a", "b"), null))
                .hasSize(2).allMatch(j -> j.getStartDate() == null);
    }

    @Test
    void generateSchedule_ajustesSinFecha_sinFechas() {
        assertThat(rules().generateSchedule(List.of("a", "b"), new LeagueSettings()))
                .allMatch(j -> j.getStartDate() == null);
    }

    // ── mercado ─────────────────────────────────────────────────────────────

    @Test
    void isMarketOpen_cadaVentanaPreguntaLaSuya() {
        JornadaWindowService windows = mock(JornadaWindowService.class);
        ScheduleEntity schedule = new ScheduleEntity();
        LeagueSettings settings = new LeagueSettings();
        when(windows.isStealWindowOpen(schedule, settings)).thenReturn(true);
        when(windows.isSwapWindowOpen(schedule, settings)).thenReturn(false);
        StandardRules rules = new StandardRules(windows);

        assertThat(rules.isMarketOpen(schedule, settings, MarketWindow.STEAL)).isTrue();
        assertThat(rules.isMarketOpen(schedule, settings, MarketWindow.SWAP)).isFalse();
    }

    @Test
    void isMarketOpen_viernes_robosCerradosYSwapAbierto() {
        StandardRules friday = at(LocalDateTime.of(2026, 6, 5, 10, 0));
        ScheduleEntity schedule = schedule(jornada(1, START, MatchStatus.PENDING));
        assertThat(friday.isMarketOpen(schedule, null, MarketWindow.STEAL)).isFalse();
        assertThat(friday.isMarketOpen(schedule, null, MarketWindow.SWAP)).isTrue();
    }

    @Test
    void marketDeadline_cierresDeLaSemanaDeLaJornada() {
        Jornada jornada = jornada(1, START, MatchStatus.PENDING);
        assertThat(rules().marketDeadline(jornada, null, MarketWindow.STEAL)).contains(LocalDateTime.of(2026, 6, 4, 23, 59));
        assertThat(rules().marketDeadline(jornada, null, MarketWindow.SWAP)).contains(LocalDateTime.of(2026, 6, 5, 16, 0));
    }

    @Test
    void marketDeadline_sinFecha_vacio() {
        assertThat(rules().marketDeadline(jornada(1, MatchStatus.PENDING), null, MarketWindow.STEAL)).isEmpty();
    }

    // ── bloqueo hasta fin de jornada ────────────────────────────────────────

    @Test
    void lockOnEntry_bloqueaHastaLaJornadaActiva() {
        DraftPick pick = lockedThrough(null);
        pick.setLockedUntil(Instant.now());
        rules().lockOnEntry(pick, schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.COMPLETED),
                jornada(3, MatchStatus.PENDING)));
        assertThat(pick.getLockedThroughJornada()).isEqualTo(3);
        assertThat(pick.getLockedUntil()).isNull();
    }

    @Test
    void lockOnEntry_temporadaTerminada_409() {
        assertThatThrownBy(() -> rules().lockOnEntry(lockedThrough(null), schedule(jornada(1, MatchStatus.COMPLETED))))
                .isInstanceOf(IllegalStateException.class).hasMessage("La temporada ha terminado");
    }

    @Test
    void lockedMessage() {
        assertThat(rules().lockedMessage(lockedThrough(2), schedule())).isEqualTo("'Lapras' está bloqueado hasta que termine la jornada 2.");
    }

    @Test
    void isLocked_jornadaPendiente_true() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.COMPLETED, MatchStatus.PENDING));
        assertThat(rules().isLocked(lockedThrough(2), schedule)).isTrue();
    }

    @Test
    void isLocked_jornadaCompletada_false() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.COMPLETED, MatchStatus.COMPLETED));
        assertThat(rules().isLocked(lockedThrough(2), schedule)).isFalse();
    }

    @Test
    void isLocked_resultadoDeshecho_vuelveABloquear() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.COMPLETED));
        DraftPick pick = lockedThrough(2);
        StandardRules rules = rules();
        assertThat(rules.isLocked(pick, schedule)).isFalse();

        schedule.getJornadas().get(1).getMatches().getFirst().setStatus(MatchStatus.PENDING);
        assertThat(rules.isLocked(pick, schedule)).isTrue();
    }

    @Test
    void isLocked_sinJornada_false() {
        assertThat(rules().isLocked(lockedThrough(null), schedule(jornada(1, MatchStatus.PENDING)))).isFalse();
    }

    @Test
    void isLocked_jornadaInexistente_false() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.PENDING), jornada(2, MatchStatus.PENDING));
        assertThat(rules().isLocked(lockedThrough(9), schedule)).isFalse();
    }

    // ── alineación ──────────────────────────────────────────────────────────

    @Test
    void requireLineupOpen_partidoJugado_409() {
        Jornada j1 = jornada(1, START, MatchStatus.COMPLETED, MatchStatus.PENDING);
        ScheduleEntity schedule = schedule(j1);
        assertThatThrownBy(() -> at(SATURDAY).requireLineupOpen(schedule, j1, j1.getMatches().getFirst(), null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Solo se puede declarar la alineación de un partido pendiente de la jornada actual.");
    }

    @Test
    void requireLineupOpen_jornadaNoActiva_409() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        Jornada j2 = jornada(2, "2026-06-13", MatchStatus.PENDING);
        ScheduleEntity schedule = schedule(j1, j2);
        assertThatThrownBy(() -> at(SATURDAY).requireLineupOpen(schedule, j2, j2.getMatches().getFirst(), null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Solo se puede declarar la alineación de un partido pendiente de la jornada actual.");
    }

    @Test
    void requireLineupOpen_sinFecha_409() {
        Jornada j1 = jornada(1, MatchStatus.PENDING);
        assertThatThrownBy(() -> at(SATURDAY).requireLineupOpen(schedule(j1), j1, j1.getMatches().getFirst(), null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La alineación se declara con las fechas de la temporada configuradas.");
    }

    @Test
    void requireLineupOpen_mercadoSinCerrar_409ConLaHora() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        assertThatThrownBy(() -> at(WEDNESDAY).requireLineupOpen(schedule(j1), j1, j1.getMatches().getFirst(), null, "ash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La alineación se puede declarar desde el cierre del mercado (05/06 16:00).");
    }

    @Test
    void requireLineupOpen_mercadoCerrado_ok() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        assertThatCode(() -> at(SATURDAY).requireLineupOpen(schedule(j1), j1, j1.getMatches().getFirst(), null, "ash"))
                .doesNotThrowAnyException();
    }

    @Test
    void lineupPeriod_antesYDespuesDelCierre() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        ScheduleEntity schedule = schedule(j1);
        assertThat(at(WEDNESDAY).isLineupPending(schedule, j1, null)).isTrue();
        assertThat(at(WEDNESDAY).isLineupOpen(schedule, j1, null)).isFalse();
        assertThat(at(SATURDAY).isLineupOpen(schedule, j1, null)).isTrue();
        assertThat(at(SATURDAY).isLineupPending(schedule, j1, null)).isFalse();
        assertThat(rules().lineupOpensAt(j1, null)).contains(LocalDateTime.of(2026, 6, 5, 16, 0));
    }

    // ── import de replays ───────────────────────────────────────────────────

    @Test
    void autoImportCandidates_mercadoCerrado_pendientesDeLaActiva() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING, MatchStatus.COMPLETED);
        Jornada j2 = jornada(2, "2026-06-13", MatchStatus.PENDING);
        assertThat(at(SATURDAY).autoImportCandidates(schedule(j1, j2), null)).containsExactly(j1.getMatches().getFirst());
    }

    @Test
    void autoImportCandidates_mercadoAbierto_vacio() {
        assertThat(at(WEDNESDAY).autoImportCandidates(schedule(jornada(1, START, MatchStatus.PENDING)), null)).isEmpty();
    }

    @Test
    void autoImportCandidates_jornadaSinFecha_vacio() {
        assertThat(at(SATURDAY).autoImportCandidates(schedule(jornada(1, MatchStatus.PENDING)), null)).isEmpty();
    }

    @Test
    void autoImportCandidates_temporadaTerminada_vacio() {
        assertThat(at(SATURDAY).autoImportCandidates(schedule(jornada(1, START, MatchStatus.COMPLETED)), null)).isEmpty();
    }

    @Test
    void replayWindow_lunesDeLaSemanaYCierreDelMercado() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        ReplayWindow window = rules().replayWindow(j1, j1.getMatches().getFirst(), null);
        assertThat(window.fromEpoch()).isEqualTo(LocalDate.of(2026, 6, 1).atStartOfDay(LEAGUE_ZONE).toEpochSecond());
        assertThat(window.marketClosedEpoch()).isEqualTo(LocalDateTime.of(2026, 6, 5, 16, 0).atZone(LEAGUE_ZONE).toEpochSecond());
    }

    @Test
    void replayWindow_hastaOchoDiasDespuesDelLunes() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        ReplayWindow window = rules().replayWindow(j1, j1.getMatches().getFirst(), null);
        assertThat(window.untilEpoch()).isEqualTo(window.fromEpoch() + ReplayCandidates.WEEK_SECONDS);
    }

    @Test
    void protectedUntil_siempreVacio() {
        Jornada j1 = jornada(1, START, MatchStatus.PENDING);
        Match match = j1.getMatches().getFirst();
        match.setPlayer1Lineup(new MatchLineup(List.of("Lapras"), null, List.of(), Instant.now()));
        match.setPlayer2Lineup(new MatchLineup(List.of("Onix"), null, List.of(), Instant.now()));
        assertThat(rules().protectedUntil(match)).isEmpty();
    }

    @Test
    void replayWindow_sinFecha_nulls() {
        Jornada j1 = jornada(1, MatchStatus.PENDING);
        assertThat(rules().replayWindow(j1, j1.getMatches().getFirst(), null)).isEqualTo(new ReplayWindow(null, null, null));
    }

    // ── temporada ───────────────────────────────────────────────────────────

    @Test
    void isShiftableYHasSeasonStarted_lasDecideLaVentanaDeJornadas() {
        JornadaWindowService windows = mock(JornadaWindowService.class);
        ScheduleEntity schedule = new ScheduleEntity();
        Jornada jornada = jornada(1, START, MatchStatus.PENDING);
        LeagueSettings settings = new LeagueSettings();
        when(windows.isShiftable(schedule, jornada)).thenReturn(true);
        when(windows.hasSeasonStarted(schedule, settings)).thenReturn(true);
        StandardRules rules = new StandardRules(windows);

        assertThat(rules.isShiftable(schedule, jornada)).isTrue();
        assertThat(rules.hasSeasonStarted(schedule, settings)).isTrue();
        ScheduleEntity other = new ScheduleEntity();
        other.setLeagueId("otra");
        assertThat(rules.isShiftable(other, jornada)).isFalse();
        assertThat(rules.hasSeasonStarted(schedule, null)).isFalse();
    }
}

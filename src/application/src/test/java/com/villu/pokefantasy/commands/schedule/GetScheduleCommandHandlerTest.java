package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.league.LeagueMembershipGuard;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import com.villu.pokefantasy.response.ScheduleResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetScheduleCommandHandlerTest {

    @Mock private ScheduleRepository scheduleRepository;
    @Mock private LeagueRepository leagueRepository;
    @Mock private JornadaWindowService jornadaWindowService;
    @Mock private LeagueMembershipGuard leagueMembershipGuard;

    private GetScheduleCommandHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GetScheduleCommandHandler(scheduleRepository, leagueRepository, com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(jornadaWindowService), leagueMembershipGuard);
    }

    @Test
    void handle_noSchedule_returnsNull() {
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.empty());

        assertThat(handler.handle(new GetScheduleCommand("l1", "ash"))).isNull();
    }

    @Test
    void handle_propagatesWindowFlagsFromService() {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId("l1");
        Match m = new Match("m1", "ash", "brock", "ash", MatchStatus.COMPLETED);
        m.setWinnerScore(3);
        m.setLoserScore(1);
        // startDate null → toResponse no calcula deadlines, solo las flags de ventana
        Jornada j = new Jornada(1, new ArrayList<>(List.of(m)), null);
        schedule.setJornadas(new ArrayList<>(List.of(j)));

        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        when(leagueRepository.findById("l1")).thenReturn(Optional.empty());
        when(jornadaWindowService.isStealWindowOpen(schedule, null)).thenReturn(true);
        when(jornadaWindowService.isSwapWindowOpen(schedule, null)).thenReturn(false);

        ScheduleResponse response = handler.handle(new GetScheduleCommand("l1", "ash"));

        assertThat(response.getLeagueId()).isEqualTo("l1");
        assertThat(response.getJornadas()).hasSize(1);
        assertThat(response.isStealWindowOpen()).isTrue();
        assertThat(response.isSwapWindowOpen()).isFalse();
        ScheduleResponse.MatchResponse match = response.getJornadas().get(0).getMatches().get(0);
        assertThat(match.getWinnerScore()).isEqualTo(3);
        assertThat(match.getLoserScore()).isEqualTo(1);
    }

    @Test
    void marksShiftableJornadasAndSeasonStarted() {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId("l1");
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(new Match("m1", "ash", "brock", "ash", MatchStatus.COMPLETED))), null);
        Jornada j2 = new Jornada(2, new ArrayList<>(List.of(new Match("m2", "ash", "brock", null, MatchStatus.PENDING))), null);
        Jornada j3 = new Jornada(3, new ArrayList<>(List.of(new Match("m3", "brock", "ash", null, MatchStatus.PENDING))), null);
        schedule.setJornadas(new ArrayList<>(List.of(j1, j2, j3)));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        when(leagueRepository.findById("l1")).thenReturn(Optional.empty());
        when(jornadaWindowService.isShiftable(schedule, j1)).thenReturn(false);
        when(jornadaWindowService.isShiftable(schedule, j2)).thenReturn(true);
        when(jornadaWindowService.isShiftable(schedule, j3)).thenReturn(true);
        when(jornadaWindowService.hasSeasonStarted(schedule, null)).thenReturn(true);

        ScheduleResponse response = handler.handle(new GetScheduleCommand("l1", "ash"));

        assertThat(response.getJornadas()).extracting(ScheduleResponse.JornadaResponse::getShiftable)
                .containsExactly(false, true, true);
        assertThat(response.getSeasonStarted()).isTrue();
    }

    // ── Alineaciones ────────────────────────────────────────────────────────────

    private static final MatchLineup ASH_LINEUP =
            new MatchLineup(List.of("pikachu"), "https://pokepast.es/a", List.of("En el paste falta x."), Instant.EPOCH);
    private static final MatchLineup MISTY_LINEUP = new MatchLineup(List.of("starmie"), null, List.of(), Instant.EPOCH);

    /** Partido ash vs misty en una jornada sin fecha (el mock no calcula cierres). */
    private ScheduleEntity scheduleWith(Match match) {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId("l1");
        schedule.setJornadas(new ArrayList<>(List.of(new Jornada(1, new ArrayList<>(List.of(match)), null))));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        when(leagueRepository.findById("l1")).thenReturn(Optional.empty());
        return schedule;
    }

    private ScheduleResponse.MatchResponse matchSeenBy(String username) {
        return handler.handle(new GetScheduleCommand("l1", username)).getJornadas().get(0).getMatches().get(0);
    }

    @Test
    void express_devuelveFormatoFindeYProtectedUntil() {
        // Sábado 10:30; las dos alineaciones enviadas a las 10:00: protegidas hasta las 12:00.
        java.time.ZoneId zone = JornadaWindowService.LEAGUE_ZONE;
        LocalDateTime now = LocalDateTime.of(2026, 12, 12, 10, 30);
        handler = new GetScheduleCommandHandler(scheduleRepository, leagueRepository,
                com.villu.pokefantasy.league.format.FormatRulesFixtures.at(jornadaWindowService,
                        java.time.Clock.fixed(now.atZone(zone).toInstant(), zone)),
                leagueMembershipGuard);
        Instant revealed = now.minusMinutes(30).atZone(zone).toInstant();
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        match.setPlayer1Lineup(new MatchLineup(List.of("pikachu"), null, List.of(), revealed));
        match.setPlayer2Lineup(new MatchLineup(List.of("starmie"), null, List.of(), revealed));
        scheduleWith(match);
        com.villu.pokefantasy.repository.entity.LeagueEntity league = new com.villu.pokefantasy.repository.entity.LeagueEntity();
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));

        ScheduleResponse response = handler.handle(new GetScheduleCommand("l1", "ash"));

        assertThat(response.getFormat()).isEqualTo(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        assertThat(response.getExpressWeekend()).isEqualTo("2026-12-12");
        assertThat(response.getJornadas().getFirst().getMatches().getFirst().getProtectedUntil())
                .isEqualTo(revealed.plus(java.time.Duration.ofHours(2)).toString());
    }

    @Test
    void normal_formatoStandardSinProtected() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        match.setPlayer1Lineup(ASH_LINEUP);
        match.setPlayer2Lineup(MISTY_LINEUP);
        scheduleWith(match);

        ScheduleResponse response = handler.handle(new GetScheduleCommand("l1", "ash"));

        assertThat(response.getFormat()).isEqualTo(com.villu.pokefantasy.dto.LeagueFormat.STANDARD);
        assertThat(response.getExpressWeekend()).isNull();
        assertThat(response.getJornadas().getFirst().getMatches().getFirst().getProtectedUntil()).isNull();
    }

    @Test
    void lineup_beforeReveal_onlyOwnIsVisible() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        match.setPlayer1Lineup(ASH_LINEUP);
        scheduleWith(match);

        ScheduleResponse.MatchResponse ash = matchSeenBy("ash");
        assertThat(ash.isPlayer1LineupSubmitted()).isTrue();
        assertThat(ash.isPlayer2LineupSubmitted()).isFalse();
        assertThat(ash.getPlayer1Lineup().getPokemonNames()).containsExactly("pikachu");
        assertThat(ash.getPlayer1Lineup().getPasteUrl()).isEqualTo("https://pokepast.es/a");
        assertThat(ash.getPlayer1Lineup().getPasteWarnings()).containsExactly("En el paste falta x.");

        ScheduleResponse.MatchResponse misty = matchSeenBy("misty");
        assertThat(misty.isPlayer1LineupSubmitted()).isTrue();
        assertThat(misty.getPlayer1Lineup()).isNull();

        assertThat(matchSeenBy("brock").getPlayer1Lineup()).isNull();
    }

    @Test
    void lineup_afterReveal_everyoneSeesBoth() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        match.setPlayer1Lineup(ASH_LINEUP);
        match.setPlayer2Lineup(MISTY_LINEUP);
        scheduleWith(match);

        ScheduleResponse.MatchResponse brock = matchSeenBy("brock");
        assertThat(brock.getPlayer1Lineup().getPokemonNames()).containsExactly("pikachu");
        assertThat(brock.getPlayer2Lineup().getPokemonNames()).containsExactly("starmie");
        assertThat(brock.isLineupOpen()).isFalse();
    }

    @Test
    void lineupOpen_onlyForPlayersWhilePeriodOpenAndNotRevealed() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        ScheduleEntity schedule = scheduleWith(match);
        // Periodo abierto = jornada activa, con fecha y con el mercado cerrado (como en JornadaWindowService)
        Jornada jornada = schedule.getJornadas().get(0);
        jornada.setStartDate("2026-12-05");
        when(jornadaWindowService.getStealDeadline("2026-12-05", null)).thenReturn(LocalDateTime.of(2026, 12, 3, 23, 59));
        when(jornadaWindowService.getSwapDeadline("2026-12-05", null)).thenReturn(LocalDateTime.of(2026, 12, 4, 16, 0));
        when(jornadaWindowService.getActiveJornada(schedule)).thenReturn(Optional.of(jornada));
        when(jornadaWindowService.isLineupPeriodOpen(schedule, jornada, null)).thenReturn(true);

        assertThat(matchSeenBy("ash").isLineupOpen()).isTrue();
        assertThat(matchSeenBy("brock").isLineupOpen()).isFalse();

        match.setPlayer1Lineup(ASH_LINEUP);
        match.setPlayer2Lineup(MISTY_LINEUP);
        assertThat(matchSeenBy("ash").isLineupOpen()).isFalse();
    }

    /** Liga express del finde 2026-12-12 vista a {@code now}: ash vs misty con la alineación de misty ya enviada. */
    private void expressWithMistyDeclared(LocalDateTime now) {
        java.time.ZoneId zone = JornadaWindowService.LEAGUE_ZONE;
        handler = new GetScheduleCommandHandler(scheduleRepository, leagueRepository,
                com.villu.pokefantasy.league.format.FormatRulesFixtures.at(jornadaWindowService,
                        java.time.Clock.fixed(now.atZone(zone).toInstant(), zone)),
                leagueMembershipGuard);
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        match.setPlayer2Lineup(MISTY_LINEUP);
        scheduleWith(match);
        com.villu.pokefantasy.repository.entity.LeagueEntity league = new com.villu.pokefantasy.repository.entity.LeagueEntity();
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
    }

    @Test
    void lineupBloqueado_lineupOpenFalseConMotivo() {
        expressWithMistyDeclared(LocalDateTime.of(2026, 12, 11, 20, 0));

        ScheduleResponse.MatchResponse ash = matchSeenBy("ash");

        assertThat(ash.isLineupOpen()).isFalse();
        assertThat(ash.getLineupBlockedReason()).isEqualTo("misty ya ha declarado: las alineaciones se revelan desde "
                + "el sábado a las 00:00, declara la tuya cuando empiece el torneo.");
    }

    @Test
    void lineupSinMotivo_lineupOpenTrue() {
        expressWithMistyDeclared(LocalDateTime.of(2026, 12, 12, 0, 0));

        ScheduleResponse.MatchResponse ash = matchSeenBy("ash");

        assertThat(ash.isLineupOpen()).isTrue();
        assertThat(ash.getLineupBlockedReason()).isNull();
    }

    @Test
    void quienNoJuega_sinMotivo() {
        expressWithMistyDeclared(LocalDateTime.of(2026, 12, 11, 20, 0));

        ScheduleResponse.MatchResponse brock = matchSeenBy("brock");

        assertThat(brock.isLineupOpen()).isFalse();
        assertThat(brock.getLineupBlockedReason()).isNull();
    }

    @Test
    void lineupPending_onlyForPlayersOfPendingNotRevealedMatches() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        ScheduleEntity schedule = scheduleWith(match);
        when(jornadaWindowService.isLineupPeriodPending(schedule, schedule.getJornadas().get(0), null)).thenReturn(true);

        assertThat(matchSeenBy("ash").isLineupPending()).isTrue();
        assertThat(matchSeenBy("brock").isLineupPending()).isFalse();
        match.setStatus(MatchStatus.COMPLETED);
        assertThat(matchSeenBy("ash").isLineupPending()).isFalse();
    }

    @Test
    void importedMatch_exposesReplaysAndWarningsToEveryone() {
        Match match = new Match("m1", "ash", "misty", "ash", MatchStatus.COMPLETED);
        match.setReplayIds(List.of("g1", "g2"));
        match.setImportWarnings(List.of("ash llevó Raichu, que no está en su alineación."));
        scheduleWith(match);

        ScheduleResponse.MatchResponse seen = matchSeenBy("brock");
        assertThat(seen.getReplayIds()).containsExactly("g1", "g2");
        assertThat(seen.getImportWarnings()).containsExactly("ash llevó Raichu, que no está en su alineación.");
    }

    @Test
    void lineupOpensAt_fromWindowService() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        ScheduleEntity schedule = scheduleWith(match);
        when(jornadaWindowService.lineupOpensAt(schedule.getJornadas().get(0), null))
                .thenReturn(Optional.of(LocalDateTime.of(2026, 6, 5, 16, 0)));

        assertThat(handler.handle(new GetScheduleCommand("l1", "ash")).getJornadas().get(0).getLineupOpensAt())
                .isEqualTo("2026-06-05T16:00");
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(GetScheduleCommand.class);
    }
}

package com.villu.pokefantasy.commands.league;

import static org.mockito.Mockito.never;
import com.villu.pokefantasy.commands.closedlist.TierAssignmentService;
import com.villu.pokefantasy.dto.BattleGameType;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.TeamSheet;
import com.villu.pokefantasy.exception.ForbiddenOperationException;
import com.villu.pokefantasy.league.LeagueAdminGuard;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UpdateLeagueSettingsCommandHandlerTest {

    @Mock private LeagueRepository leagueRepository;
    @Mock private DraftRepository draftRepository;
    @Mock private LeagueAdminGuard leagueAdminGuard;
    @Mock private ScheduleRepository scheduleRepository;
    @Mock private TierAssignmentService tierAssignmentService;

    private UpdateLeagueSettingsCommandHandler handler;

    @BeforeEach
    void setUp() {
        handler = new UpdateLeagueSettingsCommandHandler(
                leagueRepository, draftRepository, leagueAdminGuard, scheduleRepository, tierAssignmentService,
                com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(new com.villu.pokefantasy.commands.schedule.JornadaWindowService()));
    }

    private LeagueEntity leagueWithAdmin(String adminName) {
        LeagueEntity l = new LeagueEntity();
        l.setId("l1");
        l.setMembers(List.of(new LeagueMember(adminName, LeagueRole.ADMIN, 0)));
        return l;
    }

    private static UpdateLeagueSettingsCommand cmd(Integer coinsPerWin, Integer coinsPerLoss,
                                                    Integer s, Integer a, Integer b, Integer c, Integer d) {
        return new UpdateLeagueSettingsCommand("l1", coinsPerWin, coinsPerLoss, s, a, b, c, d, null, null,
                20, 20, 20, 20, 20, null, null, null, null, null, null, null, null, null, "ash");
    }

    private static UpdateLeagueSettingsCommand validCmd() {
        return cmd(200, 30, 500, 400, 300, 200, 100);
    }

    private static UpdateLeagueSettingsCommand cmdWithPcts(Integer pctS, Integer pctA, Integer pctB,
                                                            Integer pctC, Integer pctD) {
        return new UpdateLeagueSettingsCommand("l1", 100, 50, 500, 400, 300, 200, 100, null, null,
                pctS, pctA, pctB, pctC, pctD, null, null, null, null, null, null, null, null, null, "ash");
    }

    @Test
    void handle_nullCoinsPerWin_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmd(null, 50, 500, 400, 300, 200, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Indica");
    }

    @Test
    void handle_nullCoinsPerLoss_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmd(100, null, 500, 400, 300, 200, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Indica");
    }

    @Test
    void handle_negativeCoinsPerWin_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmd(-5, 50, 500, 400, 300, 200, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negativ");
    }

    @Test
    void handle_negativeCoinsPerLoss_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmd(100, -1, 500, 400, 300, 200, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negativ");
    }

    @Test
    void handle_nullTierPrice_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmd(100, 50, null, 400, 300, 200, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Indica");
    }

    @Test
    void handle_negativeTierPrice_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmd(100, 50, 500, -10, 300, 200, 100)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negativ");
    }

    @Test
    void handle_notAdmin_propagatesForbidden() {
        when(leagueAdminGuard.requireLeagueAdmin("l1", "brock"))
                .thenThrow(new ForbiddenOperationException("not admin"));

        assertThatThrownBy(() -> handler.handle(
                new UpdateLeagueSettingsCommand("l1", 100, 50, 500, 400, 300, 200, 100, null, null, 20, 20, 20, 20, 20, null, null, null, null, null, null, null, null, null, "brock")))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void handle_noDraft_savesSettings() {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());

        // Should not throw — settings can be edited when there is no draft yet
        handler.handle(validCmd());

        verify(leagueRepository).save(league);
    }

    @Test
    void handle_draftInProgress_throwsIllegalState() {
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(leagueWithAdmin("ash"));

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.IN_PROGRESS);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> handler.handle(validCmd()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("en curso");
    }

    @Test
    void handle_draftInSetup_savesSettingsWithoutRetiering() {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.PENDING);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        handler.handle(validCmd());

        verify(leagueRepository).save(league);
        verify(tierAssignmentService, never()).assignTiersToPool(any(), any());
    }

    @Test
    void handle_tierPctSumNot100_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmdWithPcts(30, 30, 20, 10, 5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("deben sumar 100");
    }

    @Test
    void handle_nullTierPct_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmdWithPcts(null, 20, 20, 20, 20)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Indica");
    }

    @Test
    void handle_negativeTierPct_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(cmdWithPcts(-10, 30, 30, 30, 20)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negativ");
    }

    @Test
    void handle_validCommand_savesSettings() {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        handler.handle(validCmd());

        ArgumentCaptor<LeagueEntity> captor = ArgumentCaptor.forClass(LeagueEntity.class);
        verify(leagueRepository).save(captor.capture());
        assertThat(captor.getValue().getSettings().getCoinsPerWin()).isEqualTo(200);
        assertThat(captor.getValue().getSettings().getCoinsPerLoss()).isEqualTo(30);
        assertThat(captor.getValue().getSettings().getPriceTierS()).isEqualTo(500);
        assertThat(captor.getValue().getSettings().getPriceTierA()).isEqualTo(400);
        assertThat(captor.getValue().getSettings().getPriceTierB()).isEqualTo(300);
        assertThat(captor.getValue().getSettings().getPriceTierC()).isEqualTo(200);
        assertThat(captor.getValue().getSettings().getPriceTierD()).isEqualTo(100);
        assertThat(captor.getValue().getSettings().getTierPctS()).isEqualTo(20);
        assertThat(captor.getValue().getSettings().getTierPctD()).isEqualTo(20);
    }

    @Test
    void handle_draftCompleted_keepsPoolTiers() {
        // Los tiers ajustados a mano al preparar el draft fijan precios y cláusulas: guardar no los pisa
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        handler.handle(validCmd());

        verify(leagueRepository).save(league);
        verify(tierAssignmentService, never()).assignTiersToPool(any(), any());
    }

    @Test
    void handle_noDraftYet_recalculatesPoolTiers() {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());

        handler.handle(validCmd());

        verify(tierAssignmentService).assignTiersToPool(eq("l1"), any(LeagueSettings.class));
    }

    @Test
    void handle_seasonStartDate_updatesJornadaDates() throws Exception {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        // Build a schedule with 2 jornadas (no startDate yet)
        Match m1 = new Match("mid1", "ash", "brock", null, MatchStatus.PENDING);
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(m1)), null);
        Match m2 = new Match("mid2", "brock", "ash", null, MatchStatus.PENDING);
        Jornada j2 = new Jornada(2, new ArrayList<>(List.of(m2)), null);
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId("l1");
        schedule.setJornadas(new ArrayList<>(List.of(j1, j2)));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        UpdateLeagueSettingsCommand cmd = new UpdateLeagueSettingsCommand(
                "l1", 100, 50, 500, 400, 300, 200, 100, "2026-06-06", 20, 20, 20, 20, 20, 20, null, null, null, null, null, null, null, null, null, "ash");
        handler.handle(cmd);

        // Schedule should be saved with updated dates
        ArgumentCaptor<ScheduleEntity> scheduleCaptor = ArgumentCaptor.forClass(ScheduleEntity.class);
        verify(scheduleRepository).save(scheduleCaptor.capture());
        ScheduleEntity saved = scheduleCaptor.getValue();
        assertThat(saved.getJornadas().get(0).getStartDate()).isEqualTo("2026-06-06");
        assertThat(saved.getJornadas().get(1).getStartDate()).isEqualTo("2026-06-13");
    }

    private static UpdateLeagueSettingsCommand cmdWithSeasonStart(String seasonStartDate) {
        return new UpdateLeagueSettingsCommand(
                "l1", 100, 50, 500, 400, 300, 200, 100, seasonStartDate, 20, 20, 20, 20, 20, 20,
                null, null, null, null, null, null, null, null, null, "ash");
    }

    @Test
    void handle_sameSeasonStartDate_keepsShiftedDates() {
        LeagueEntity league = leagueWithAdmin("ash");
        league.setSettings(LeagueSettings.builder().seasonStartDate("2026-06-06").build());
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        // La jornada 2 se aplazó una semana: 06-06 y 06-20.
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(new Match("mid1", "ash", "brock", null, MatchStatus.PENDING))), "2026-06-06");
        Jornada j2 = new Jornada(2, new ArrayList<>(List.of(new Match("mid2", "brock", "ash", null, MatchStatus.PENDING))), "2026-06-20");
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(j1, j2)));
        org.mockito.Mockito.lenient().when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        handler.handle(cmdWithSeasonStart("2026-06-06"));

        assertThat(j1.getStartDate()).isEqualTo("2026-06-06");
        assertThat(j2.getStartDate()).isEqualTo("2026-06-20");
        verify(scheduleRepository, never()).save(any());
    }

    /** Una liga express no tiene fecha de inicio: cambiarla escribiría fechas en sus jornadas. */
    @Test
    void express_seasonStartDateNueva_400() {
        LeagueEntity league = leagueWithAdmin("ash");
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(cmdWithSeasonStart("2026-12-12")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Una liga express no tiene fecha de inicio: el torneo se juega el fin de semana elegido.");
        verify(leagueRepository, never()).save(any());
    }

    /** Un front que reenvía el formulario con la fecha que ya tenía guardada no falla ni mueve nada. */
    @Test
    void express_mismaSeasonStartDate_guarda() {
        LeagueEntity league = leagueWithAdmin("ash");
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        league.setSettings(LeagueSettings.builder().seasonStartDate("2026-11-07").build());
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());

        handler.handle(cmdWithSeasonStart("2026-11-07"));

        verify(leagueRepository).save(league);
        verify(scheduleRepository, never()).save(any());
    }

    @Test
    void handle_seasonStartDateMoved_beforeStart_keepsGaps() {
        LeagueEntity league = leagueWithAdmin("ash");
        league.setSettings(LeagueSettings.builder().seasonStartDate("2027-06-05").build());
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        // Sin empezar (fechas futuras, sin resultados) y con la jornada 2 aplazada una semana
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(new Match("mid1", "ash", "brock", null, MatchStatus.PENDING))), "2027-06-05");
        Jornada j2 = new Jornada(2, new ArrayList<>(List.of(new Match("mid2", "brock", "ash", null, MatchStatus.PENDING))), "2027-06-19");
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(j1, j2)));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        handler.handle(cmdWithSeasonStart("2027-06-12"));

        assertThat(j1.getStartDate()).isEqualTo("2027-06-12");
        assertThat(j2.getStartDate()).isEqualTo("2027-06-26");
        verify(scheduleRepository).save(schedule);
    }

    @Test
    void handle_seasonStartDateMoved_measuresFromJornada1_notFromStoredDate() {
        LeagueEntity league = leagueWithAdmin("ash");
        // Ajuste desfasado: la jornada 1 está realmente el 06-12
        league.setSettings(LeagueSettings.builder().seasonStartDate("2027-06-05").build());
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(new Match("mid1", "ash", "brock", null, MatchStatus.PENDING))), "2027-06-12");
        Jornada j2 = new Jornada(2, new ArrayList<>(List.of(new Match("mid2", "brock", "ash", null, MatchStatus.PENDING))), "2027-06-26");
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(j1, j2)));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        handler.handle(cmdWithSeasonStart("2027-06-19"));

        assertThat(j1.getStartDate()).isEqualTo("2027-06-19");
        assertThat(j2.getStartDate()).isEqualTo("2027-07-03");
    }

    @Test
    void handle_seasonStartDateMoved_someJornadaWithoutDate_weeklyFill() {
        LeagueEntity league = leagueWithAdmin("ash");
        league.setSettings(LeagueSettings.builder().seasonStartDate("2027-06-05").build());
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(new Match("mid1", "ash", "brock", null, MatchStatus.PENDING))), "2027-06-05");
        Jornada j2 = new Jornada(2, new ArrayList<>(List.of(new Match("mid2", "brock", "ash", null, MatchStatus.PENDING))), null);
        Jornada j3 = new Jornada(3, new ArrayList<>(List.of(new Match("mid3", "ash", "brock", null, MatchStatus.PENDING))), "2027-06-26");
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(j1, j2, j3)));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        handler.handle(cmdWithSeasonStart("2027-06-12"));

        assertThat(List.of(j1.getStartDate(), j2.getStartDate(), j3.getStartDate()))
                .containsExactly("2027-06-12", "2027-06-19", "2027-06-26");
    }

    @Test
    void handle_seasonStartDateChanged_scheduleWithoutJornadas_noError() {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        ScheduleEntity schedule = new ScheduleEntity();
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        handler.handle(cmdWithSeasonStart("2027-06-12"));

        verify(scheduleRepository, never()).save(any());
    }

    @Test
    void handle_seasonStartDateChanged_afterSeasonStarted_conflict() {
        LeagueEntity league = leagueWithAdmin("ash");
        league.setSettings(LeagueSettings.builder().seasonStartDate("2026-06-06").build());
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        Jornada j1 = new Jornada(1, new ArrayList<>(List.of(new Match("mid1", "ash", "brock", "ash", MatchStatus.COMPLETED))), "2026-06-06");
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(j1)));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        assertThatThrownBy(() -> handler.handle(cmdWithSeasonStart("2026-06-13")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Aplazar");
        verify(leagueRepository, never()).save(any());
        assertThat(league.getSettings().getSeasonStartDate()).isEqualTo("2026-06-06");
    }

    @Test
    void handle_customWindowSettings_persistedCorrectly() {
        LeagueEntity league = leagueWithAdmin("ash");
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(league);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());

        UpdateLeagueSettingsCommand cmd = new UpdateLeagueSettingsCommand(
                "l1", 100, 50, 500, 400, 300, 200, 100, null, null, 20, 20, 20, 20, 20, null,
                3, "18:00", 4, "12:00", null, null, null, null, "ash");
        handler.handle(cmd);

        ArgumentCaptor<LeagueEntity> captor = ArgumentCaptor.forClass(LeagueEntity.class);
        verify(leagueRepository).save(captor.capture());
        LeagueSettings saved = captor.getValue().getSettings();
        assertThat(saved.getStealWindowCloseDay()).isEqualTo(3);
        assertThat(saved.getStealWindowCloseTime()).isEqualTo("18:00");
        assertThat(saved.getSwapWindowCloseDay()).isEqualTo(4);
        assertThat(saved.getSwapWindowCloseTime()).isEqualTo("12:00");
    }

    private static UpdateLeagueSettingsCommand battleCmd(BattleGameType gameType, Integer pickedTeamSize,
                                                         TeamSheet teamSheet, Integer bestOf) {
        return new UpdateLeagueSettingsCommand("l1", 100, 50, 500, 400, 300, 200, 100, null, null,
                20, 20, 20, 20, 20, null, null, null, null, null, gameType, pickedTeamSize, teamSheet, bestOf, "ash");
    }

    private LeagueSettings savedWith(UpdateLeagueSettingsCommand cmd) {
        when(leagueAdminGuard.requireLeagueAdmin("l1", "ash")).thenReturn(leagueWithAdmin("ash"));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.empty());
        handler.handle(cmd);
        ArgumentCaptor<LeagueEntity> captor = ArgumentCaptor.forClass(LeagueEntity.class);
        verify(leagueRepository).save(captor.capture());
        return captor.getValue().getSettings();
    }

    @Test
    void handle_nullBattleFields_storeDefaults() {
        LeagueSettings saved = savedWith(battleCmd(null, null, null, null));

        assertThat(saved.getBattleGameType()).isEqualTo(BattleGameType.DOUBLES);
        assertThat(saved.getPickedTeamSize()).isEqualTo(4);
        assertThat(saved.getTeamSheet()).isEqualTo(TeamSheet.CLOSED);
        assertThat(saved.getBestOf()).isEqualTo(3);
    }

    @Test
    void handle_validBattleFields_stored() {
        LeagueSettings saved = savedWith(battleCmd(BattleGameType.SINGLES, 6, TeamSheet.OPEN, 1));

        assertThat(saved.getBattleGameType()).isEqualTo(BattleGameType.SINGLES);
        assertThat(saved.getPickedTeamSize()).isEqualTo(6);
        assertThat(saved.getTeamSheet()).isEqualTo(TeamSheet.OPEN);
        assertThat(saved.getBestOf()).isEqualTo(1);
    }

    @Test
    void handle_pickedTeamSizeOutOfRange_throws() {
        for (int size : new int[]{0, 7}) {
            assertThatThrownBy(() -> handler.handle(battleCmd(null, size, null, null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Los Pokémon por combate deben estar entre 1 y 6.");
        }
    }

    @Test
    void handle_bestOf2_throws() {
        assertThatThrownBy(() -> handler.handle(battleCmd(null, null, null, 2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El formato de la serie debe ser al mejor de 1 o de 3.");
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(UpdateLeagueSettingsCommand.class);
    }
}

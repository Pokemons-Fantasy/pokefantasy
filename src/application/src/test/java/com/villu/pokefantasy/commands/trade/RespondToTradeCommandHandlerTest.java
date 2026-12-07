package com.villu.pokefantasy.commands.trade;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.dto.ActivityEventType;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.TradeStatus;
import com.villu.pokefantasy.exception.ForbiddenOperationException;
import com.villu.pokefantasy.exception.StaleOperationException;
import com.villu.pokefantasy.repository.ActivityEventRepository;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.TradeRepository;
import com.villu.pokefantasy.repository.entity.ActivityEventEntity;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.TradeEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RespondToTradeCommandHandlerTest {

    @Mock private TradeRepository tradeRepository;
    @Mock private DraftRepository draftRepository;
    @Mock private ScheduleRepository scheduleRepository;
    @Mock private LeagueRepository leagueRepository;
    @Mock private JornadaWindowService jornadaWindowService;
    @Mock private ActivityEventRepository activityEventRepository;

    private RespondToTradeCommandHandler handler;

    @BeforeEach
    void setUp() {
        com.villu.pokefantasy.team.LockFixtures.realJornadaRules(jornadaWindowService);
        handler = new RespondToTradeCommandHandler(
                tradeRepository, draftRepository, leagueRepository,
                new com.villu.pokefantasy.team.TeamTransferService(draftRepository, scheduleRepository, leagueRepository, com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(jornadaWindowService), org.mockito.Mockito.mock(com.villu.pokefantasy.commands.schedule.LineupWithdrawalService.class)),
                activityEventRepository);
    }

    private TradeEntity pendingTrade() {
        return TradeEntity.builder()
                .id("t1").leagueId("l1").proposer("ash").responder("brock")
                .proposerPokemonName("pikachu").proposerPokemonId(25)
                .responderPokemonName("onix").responderPokemonId(95)
                .coinsOffered(100).status(TradeStatus.PENDING).createdAt(Instant.now())
                .build();
    }

    // ── Reject ────────────────────────────────────────────────────────────────

    @Test
    void handle_reject_marksTradeRejected() {
        TradeEntity trade = pendingTrade();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        handler.handle(new RespondToTradeCommand("l1", "t1", "brock", false));

        ArgumentCaptor<TradeEntity> captor = ArgumentCaptor.forClass(TradeEntity.class);
        verify(tradeRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(TradeStatus.REJECTED);
        assertThat(captor.getValue().getResolvedAt()).isNotNull();
        verifyNoInteractions(draftRepository);
    }

    // ── Accept — full swap ────────────────────────────────────────────────────

    @Test
    void handle_accept_executesSwapAndLocksBothPicks() {
        TradeEntity trade = pendingTrade();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        when(tradeRepository.findPendingByLeagueId("l1")).thenReturn(List.of(trade));

        handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true));

        // picks intercambiados y bloqueados hasta que termine la jornada activa (2)
        assertThat(ashPick.getUsername()).isEqualTo("brock");
        assertThat(brockPick.getUsername()).isEqualTo("ash");
        assertThat(ashPick.getLockedThroughJornada()).isEqualTo(2);
        assertThat(brockPick.getLockedThroughJornada()).isEqualTo(2);
        // monedas: ash paga 100, brock recibe 100
        assertThat(league.getMembers().get(0).getCoinBalance()).isEqualTo(400);
        assertThat(league.getMembers().get(1).getCoinBalance()).isEqualTo(300);
        // trade marcado ACCEPTED
        assertThat(trade.getStatus()).isEqualTo(TradeStatus.ACCEPTED);
        verify(draftRepository).save(draft);
        verify(leagueRepository).save(league);
    }

    @Test
    void respondToTrade_conPickProtegido_409() {
        // Liga express el sábado a las 10:30; ash reveló con pikachu a las 10:00 (protegido hasta las 12:00).
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2026, 12, 12, 10, 30);
        java.time.ZoneId zone = com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;
        RespondToTradeCommandHandler expressHandler = new RespondToTradeCommandHandler(
                tradeRepository, draftRepository, leagueRepository,
                new com.villu.pokefantasy.team.TeamTransferService(draftRepository, scheduleRepository, leagueRepository,
                        com.villu.pokefantasy.league.format.FormatRulesFixtures.at(jornadaWindowService,
                                java.time.Clock.fixed(now.atZone(zone).toInstant(), zone)),
                        org.mockito.Mockito.mock(com.villu.pokefantasy.commands.schedule.LineupWithdrawalService.class)),
                activityEventRepository);
        TradeEntity trade = pendingTrade();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        draft.setPicks(new ArrayList<>(List.of(
                new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null),
                new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null))));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity.Match match = new ScheduleEntity.Match("m1", "ash", "misty", null,
                com.villu.pokefantasy.dto.MatchStatus.PENDING);
        Instant revealed = now.minusMinutes(30).atZone(zone).toInstant();
        match.setPlayer1Lineup(new ScheduleEntity.MatchLineup(List.of("Pikachu"), null, List.of(), revealed));
        match.setPlayer2Lineup(new ScheduleEntity.MatchLineup(List.of("Starmie"), null, List.of(), revealed));
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId("l1");
        schedule.setJornadas(new ArrayList<>(List.of(new ScheduleEntity.Jornada(1, new ArrayList<>(List.of(match)), null))));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));

        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));

        assertThatThrownBy(() -> expressHandler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("'pikachu' está en una alineación revelada: no se puede mover hasta que haya resultado (o hasta las 12:00).");
        verify(draftRepository, never()).save(any());
        verify(leagueRepository, never()).save(any());
    }

    // ── Error paths ───────────────────────────────────────────────────────────

    @Test
    void handle_tradeNotFound_throwsIllegalArgument() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Propuesta no encontrada");
    }

    @Test
    void handle_tradeFromAnotherLeague_isNotFound() {
        // La ruta dice l2 y el trade es de l1: se responde igual que si no existiera, sin revelarlo.
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l2", "t1", "brock", false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Propuesta no encontrada");
        verify(tradeRepository, never()).save(any());
    }

    @Test
    void handle_tradeNotPending_throwsIllegalState() {
        TradeEntity trade = pendingTrade();
        trade.setStatus(TradeStatus.ACCEPTED);
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ya no está pendiente");
    }

    @Test
    void handle_notResponder_throwsForbidden() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));

        // ash is the proposer, not the responder
        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "ash", true)))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void handle_accept_draftNotCompleted_throwsIllegalState() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.IN_PROGRESS);
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void handle_accept_noSchedule_throwsIllegalState() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        draft.setPicks(new ArrayList<>());
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aún no tiene calendario");
    }

    @Test
    void handle_accept_swapWindowClosed_throwsIllegalState() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        draft.setPicks(new ArrayList<>());
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));
        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(false);

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ventana de intercambios");
    }

    @Test
    void handle_accept_proposerPokemonMoved_cancelsTradeAndThrows() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        // only brock's onix present, ash's pikachu is gone
        draft.setPicks(new ArrayList<>(List.of(
                new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null))));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));
        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                // StaleOperationException: la transacción se confirma para persistir la cancelación.
                .isInstanceOf(StaleOperationException.class)
                .hasMessageContaining("ya no es válida");
        verify(tradeRepository).save(any(TradeEntity.class));
    }

    @Test
    void handle_accept_pickLocked_throwsIllegalState() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        // pikachu de ash entró en la jornada 2, que sigue pendiente
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        ashPick.setLockedThroughJornada(2);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("'pikachu' está bloqueado hasta que termine la jornada 2.");
    }

    @Test
    void handle_accept_insufficientProposerBalance_throwsIllegalState() {
        // pendingTrade has coinsOffered=100; ash has only 50
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));
        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 50),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("suficientes monedas");
    }

    @Test
    void handle_accept_cancelsConflictingPendingTrades() {
        TradeEntity trade = pendingTrade();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        // otherTrade also references pikachu — should be cancelled
        TradeEntity otherTrade = TradeEntity.builder()
                .id("t2").leagueId("l1").proposer("misty").responder("ash")
                .proposerPokemonName("staryu").proposerPokemonId(120)
                .responderPokemonName("pikachu").responderPokemonId(25)
                .coinsOffered(0).status(TradeStatus.PENDING).createdAt(Instant.now())
                .build();
        when(tradeRepository.findPendingByLeagueId("l1")).thenReturn(List.of(trade, otherTrade));

        handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true));

        assertThat(otherTrade.getStatus()).isEqualTo(TradeStatus.CANCELLED);
        verify(tradeRepository).save(otherTrade);
    }

    @Test
    void handle_accept_savesTradeCompletedActivityEvent() {
        TradeEntity trade = pendingTrade();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        when(tradeRepository.findPendingByLeagueId("l1")).thenReturn(List.of(trade));

        handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true));

        ArgumentCaptor<ActivityEventEntity> captor = ArgumentCaptor.forClass(ActivityEventEntity.class);
        verify(activityEventRepository).save(captor.capture());
        ActivityEventEntity saved = captor.getValue();
        assertThat(saved.getType()).isEqualTo(ActivityEventType.TRADE_COMPLETED);
        assertThat(saved.getActorUsername()).isEqualTo("ash");
        assertThat(saved.getTargetUsername()).isEqualTo("brock");
        assertThat(saved.getPokemonName()).isEqualTo("pikachu");
        assertThat(saved.getPokemonName2()).isEqualTo("onix");
        assertThat(saved.getCoinsAmount()).isEqualTo(100);
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    void acceptTrade_withZeroCoins_savesEventWithNullCoinsAmount() {
        TradeEntity zeroTrade = TradeEntity.builder()
                .id("t1").leagueId("l1").proposer("ash").responder("brock")
                .proposerPokemonName("pikachu").proposerPokemonId(25)
                .responderPokemonName("onix").responderPokemonId(95)
                .coinsOffered(0).status(TradeStatus.PENDING).createdAt(Instant.now())
                .build();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(zeroTrade));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        draft.setPicks(new ArrayList<>(List.of(
                new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null),
                new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null))));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));
        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);
        when(tradeRepository.findPendingByLeagueId("l1")).thenReturn(List.of(zeroTrade));

        handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true));

        ArgumentCaptor<ActivityEventEntity> captor = ArgumentCaptor.forClass(ActivityEventEntity.class);
        verify(activityEventRepository).save(captor.capture());
        assertThat(captor.getValue().getCoinsAmount()).isNull();
    }

    // ── Timestamp lock ────────────────────────────────────────────────────────

    @Test
    void acceptTrade_lockedPokemon_throwsIllegalState() {
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(pendingTrade()));
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        // pikachu de ash entró en la jornada 2, que sigue pendiente
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        ashPick.setLockedThroughJornada(2);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("'pikachu' está bloqueado hasta que termine la jornada 2.");
    }

    // ── Concurrencia: draft.save falla → se propaga sin compensar ─

    @Test
    void handle_draftSaveConflict_propagatesWithoutCompensating() {
        TradeEntity trade = pendingTrade();
        when(tradeRepository.findById("t1")).thenReturn(Optional.of(trade));

        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        DraftPick ashPick = new DraftPick("ash", "pikachu", 25, 1, Instant.now(), null, null);
        DraftPick brockPick = new DraftPick("brock", "onix", 95, 1, Instant.now(), null, null);
        draft.setPicks(new ArrayList<>(List.of(ashPick, brockPick)));
        when(draftRepository.findLatestByLeagueId("l1")).thenReturn(Optional.of(draft));

        ScheduleEntity schedule = com.villu.pokefantasy.team.LockFixtures.scheduleWithActiveJornada("l1", 2);
        when(scheduleRepository.findByLeagueId("l1")).thenReturn(Optional.of(schedule));
        LeagueEntity league = new LeagueEntity();
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.USER, 500),
                new LeagueMember("brock", LeagueRole.USER, 200)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(jornadaWindowService.isSwapWindowOpen(schedule, league.getSettings())).thenReturn(true);

        doThrow(new OptimisticLockingFailureException("stale draft")).when(draftRepository).save(draft);

        assertThatThrownBy(() -> handler.handle(new RespondToTradeCommand("l1", "t1", "brock", true)))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Sin compensaciones manuales: el conflicto se propaga intacto para que la transacción
        // del mediator deshaga todas las escrituras y reintente el comando.
        verify(leagueRepository, times(1)).save(any());
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(RespondToTradeCommand.class);
    }
}

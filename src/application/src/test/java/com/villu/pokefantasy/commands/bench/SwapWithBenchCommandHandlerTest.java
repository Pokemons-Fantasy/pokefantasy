package com.villu.pokefantasy.commands.bench;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.dto.ActivityEventType;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.Tier;
import com.villu.pokefantasy.exception.ForbiddenOperationException;
import com.villu.pokefantasy.league.LeagueMemberService;
import com.villu.pokefantasy.league.TierPricingService;
import com.villu.pokefantasy.repository.ActivityEventRepository;
import com.villu.pokefantasy.repository.ClosedListRepository;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.ActivityEventEntity;
import com.villu.pokefantasy.repository.entity.ClosedListEntity;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.team.TeamTransferService;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SwapWithBenchCommandHandlerTest {

    @Mock private DraftRepository draftRepository;
    @Mock private ClosedListRepository closedListRepository;
    @Mock private LeagueRepository leagueRepository;
    @Mock private ScheduleRepository scheduleRepository;
    @Mock private JornadaWindowService jornadaWindowService;
    @Mock private ActivityEventRepository activityEventRepository;

    private SwapWithBenchCommandHandler handler;

    private static final String LEAGUE_ID = "league-1";
    private static final String USERNAME = "ash";
    private static final String GIVE = "charizard";
    private static final String TAKE = "pikachu";

    @BeforeEach
    void setUp() {
        com.villu.pokefantasy.team.LockFixtures.realJornadaRules(jornadaWindowService);
        handler = new SwapWithBenchCommandHandler(
                draftRepository, closedListRepository, leagueRepository,
                new com.villu.pokefantasy.team.TeamTransferService(draftRepository, scheduleRepository, leagueRepository, com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(jornadaWindowService), org.mockito.Mockito.mock(com.villu.pokefantasy.commands.schedule.LineupWithdrawalService.class)), activityEventRepository,
                new TierPricingService());
        // Default: schedule present con la ventana de swap abierta → la comprobación de
        // tiempo pasa y cada test se centra en sus validaciones de negocio.
        lenient().when(scheduleRepository.findByLeagueId(LEAGUE_ID))
                .thenReturn(Optional.of(scheduleWithPendingJornada()));
        lenient().when(jornadaWindowService.isSwapWindowOpen(any(), any())).thenReturn(true);
        lenient().when(leagueRepository.findById(LEAGUE_ID))
                .thenReturn(Optional.of(leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 500))));
    }

    @Test
    void handle_draftNotCompleted_throwsIllegalState() {
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("con el draft completado");
    }

    @Test
    void handle_draftInProgress_throwsIllegalState() {
        DraftEntity draft = draftWithStatus(DraftStatus.IN_PROGRESS);
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void handle_leagueNotFound_throwsIllegalArgument() {
        DraftEntity draft = draftWithStatus(DraftStatus.COMPLETED);
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Liga no encontrada");
    }

    @Test
    void handle_userNotMember_throwsForbiddenOperation() {
        DraftEntity draft = draftWithStatus(DraftStatus.COMPLETED);
        LeagueEntity league = leagueWithMembers(new LeagueMember("brock", LeagueRole.USER, 0));
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(ForbiddenOperationException.class)
                .hasMessageContaining("miembro de esta liga");
    }

    @Test
    void handle_pokemonNotInTeam_throwsIllegalArgument() {
        DraftEntity draft = completedDraftWithPick(USERNAME, "squirtle", 7);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no está en tu equipo");
    }

    @Test
    void handle_pokemonNotInPool_throwsIllegalArgument() {
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no está en el pool");
    }

    @Test
    void handle_pokemonAlreadyOwned_throwsIllegalState() {
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueMember ashMember = new LeagueMember(USERNAME, LeagueRole.USER, 0);
        LeagueMember brockMember = new LeagueMember("brock", LeagueRole.USER, 0);
        LeagueEntity league = leagueWithMembers(ashMember, brockMember);

        // El nombre del pick se compara sin distinguir mayúsculas.
        draft.getPicks().add(new DraftPick("brock", TAKE.toUpperCase(), 25, 1, Instant.now(), null, null));

        ClosedListEntity entry = closedListEntry(TAKE, 25);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no está en el banquillo");
    }

    @Test
    void handle_happyPath_swapsUserPokemonAndUpdatesDraftPick() {
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));
        ClosedListEntity entry = closedListEntry(TAKE, 25);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(entry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        // Draft pick updated from charizard → pikachu (única fuente de verdad del equipo)
        ArgumentCaptor<DraftEntity> draftCaptor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(draftCaptor.capture());
        assertThat(draftCaptor.getValue().getPicks())
                .hasSize(1)
                .anyMatch(p -> USERNAME.equals(p.getUsername()) && TAKE.equals(p.getPokemonName())
                        && p.getRound() == 1)
                .noneMatch(p -> GIVE.equals(p.getPokemonName()));
    }

    @Test
    void handle_happyPath_locksTakenPickLikeAStolenOne() {
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID))
                .thenReturn(Optional.of(leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0))));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(closedListEntry(TAKE, 25)));

        Instant before = Instant.now();
        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        // El que sale de la banca queda bloqueado hasta que termine la jornada activa (1), como uno robado
        assertThat(draft.getPicks()).singleElement()
                .satisfies(p -> assertThat(p.getLockedThroughJornada()).isEqualTo(1));
    }

    @Test
    void handle_swapWindowClosed_throwsIllegalState() {
        DraftEntity draft = draftWithStatus(DraftStatus.COMPLETED);
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));

        // Build a schedule with a closed swap window
        ScheduleEntity schedule = scheduleWithPendingJornada();
        when(scheduleRepository.findByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(schedule));
        when(jornadaWindowService.isSwapWindowOpen(any(), any())).thenReturn(false);

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("El plazo cerró");
    }

    @Test
    void handle_noSchedule_throwsIllegalState() {
        // Sin schedule → bloqueado, mismo comportamiento que el robo y los trades
        DraftEntity draft = draftWithStatus(DraftStatus.COMPLETED);
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(scheduleRepository.findByLeagueId(LEAGUE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aún no tiene calendario");
    }

    // ── Tier parity + net coin change ─────────────────────────────────────────

    @Test
    void handle_giveLowerTierForHigher_paysTheDifference() {
        // D (0) → S (500): sube de tier pagando la diferencia; queda registrada en negativo en la actividad
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 700));
        league.setSettings(LeagueSettings.builder().priceTierS(500).priceTierD(0).build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.D);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.S);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        assertThat(league.getMembers().get(0).getCoinBalance()).isEqualTo(200);
        verify(leagueRepository).save(league);
        assertThat(draft.getPicks()).singleElement().satisfies(p -> assertThat(p.getPokemonName()).isEqualTo(TAKE));
        ArgumentCaptor<ActivityEventEntity> event = ArgumentCaptor.forClass(ActivityEventEntity.class);
        verify(activityEventRepository).save(event.capture());
        assertThat(event.getValue().getType()).isEqualTo(ActivityEventType.BENCH_SWAP);
        assertThat(event.getValue().getCoinsAmount()).isEqualTo(-500);
    }

    @Test
    void handle_giveLowerTierForHigher_withoutEnoughCoins_failsAndChangesNothing() {
        // D (0) → S (500) con 100 monedas: 409 y ni el equipo ni el saldo cambian
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 100));
        league.setSettings(LeagueSettings.builder().priceTierS(500).priceTierD(0).build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.D);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.S);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No tienes suficientes monedas")
                .hasMessageContaining("500")
                .hasMessageContaining("100");
        assertThat(league.getMembers().get(0).getCoinBalance()).isEqualTo(100);
        assertThat(draft.getPicks()).singleElement().satisfies(p -> assertThat(p.getPokemonName()).isEqualTo(GIVE));
        verify(draftRepository, never()).save(any());
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void handle_lockedPick_throwsIllegalState() {
        // Recién robado o intercambiado en la jornada 1, que sigue pendiente: igual que para liberarlo
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        draft.getPicks().get(0).setLockedThroughJornada(1);
        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("'" + GIVE + "' está bloqueado hasta que termine la jornada 1.");
        verify(draftRepository, never()).save(any());
    }

    @Test
    void handle_giveSameTier_noCoinChange() {
        // A → A: same tier, no net coin change
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 100));
        league.setSettings(settingsWithTierAPrice(200));
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.A);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.A);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        LeagueMember member = league.getMembers().stream()
                .filter(m -> USERNAME.equals(m.getUsername())).findFirst().orElseThrow();
        assertThat(member.getCoinBalance()).isEqualTo(100); // unchanged
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void handle_giveHigherTier_receivesRefund() {
        // S → D: player gives S (priceTierS=500), takes D (priceTierD=0) → receives 500 coins
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 100));
        league.setSettings(LeagueSettings.builder().priceTierS(500).priceTierD(0).build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.S);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.D);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        LeagueMember member = league.getMembers().stream()
                .filter(m -> USERNAME.equals(m.getUsername())).findFirst().orElseThrow();
        assertThat(member.getCoinBalance()).isEqualTo(600); // 100 + 500 refund
        verify(leagueRepository).save(league);
        verify(draftRepository).save(draft);
    }

    @Test
    void handle_insufficientCoins_throwsIllegalState() {
        // S(priceTierS=0) → A(priceTierA=200): net = 0-200 = -200, balance 50 → throws
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 50));
        league.setSettings(settingsWithTierAPrice(200)); // priceTierS=0, priceTierA=200
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.S); // S is better tier than A → allowed by parity
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.A);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No tienes suficientes monedas")
                .hasMessageContaining("200")
                .hasMessageContaining("50");
    }

    @Test
    void handle_sufficientCoins_netNegative_deductsFromBalance() {
        // S(priceTierS=0) → A(priceTierA=200): net = -200, balance 300 → 100
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 300));
        league.setSettings(settingsWithTierAPrice(200));
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.S);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.A);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        LeagueMember member = league.getMembers().stream()
                .filter(m -> USERNAME.equals(m.getUsername())).findFirst().orElseThrow();
        assertThat(member.getCoinBalance()).isEqualTo(100);
        verify(leagueRepository).save(league);
        verify(draftRepository).save(draft);
    }

    @Test
    void handle_tierB_giveA_deductsNet() {
        // A(priceTierA=0) → B(priceTierB=150): net = 0-150 = -150, balance 300 → 150
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 300));
        league.setSettings(LeagueSettings.builder().priceTierB(150).build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.A);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.B);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        LeagueMember member = league.getMembers().stream()
                .filter(m -> USERNAME.equals(m.getUsername())).findFirst().orElseThrow();
        assertThat(member.getCoinBalance()).isEqualTo(150);
    }

    @Test
    void handle_tierC_giveA_deductsNet() {
        // A(priceTierA=0) → C(priceTierC=75): net = 0-75 = -75, balance 200 → 125
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 200));
        league.setSettings(LeagueSettings.builder().priceTierC(75).build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.A);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.C);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        LeagueMember member = league.getMembers().stream()
                .filter(m -> USERNAME.equals(m.getUsername())).findFirst().orElseThrow();
        assertThat(member.getCoinBalance()).isEqualTo(125);
    }

    @Test
    void handle_nullSettings_sameTier_swapFree() {
        // No settings → all prices = 0, A→A, net=0
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.A);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.A);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        verify(leagueRepository, never()).save(any());
        verify(draftRepository).save(draft);
    }

    @Test
    void handle_nullPriceTierField_treatedAsZero() {
        // settings present but priceTierA not set → null → 0, A→A, net=0
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));
        league.setSettings(LeagueSettings.builder().build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.A);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.A);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        verify(leagueRepository, never()).save(any());
        verify(draftRepository).save(draft);
    }

    @Test
    void handle_zeroTierPrice_swapFreeRegardlessOfBalance() {
        // D → D, priceTierD=0, net=0 → free regardless of balance
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));
        LeagueSettings settings = LeagueSettings.builder().priceTierD(0).build();
        league.setSettings(settings);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.D);
        // GIVE has no stub → Optional.empty() → null tier → rank D = same as take tier D

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        verify(leagueRepository, never()).save(any());
        verify(draftRepository).save(draft);
    }

    @Test
    void handle_happyPath_savesActivityEvent() {
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 0));
        ClosedListEntity entry = closedListEntry(TAKE, 25);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(entry));

        handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE));

        ArgumentCaptor<ActivityEventEntity> captor = ArgumentCaptor.forClass(ActivityEventEntity.class);
        verify(activityEventRepository).save(captor.capture());
        ActivityEventEntity saved = captor.getValue();
        assertThat(saved.getType()).isEqualTo(ActivityEventType.BENCH_SWAP);
        assertThat(saved.getLeagueId()).isEqualTo(LEAGUE_ID);
        assertThat(saved.getActorUsername()).isEqualTo(USERNAME);
        assertThat(saved.getPokemonName()).isEqualTo(GIVE);
        assertThat(saved.getPokemonName2()).isEqualTo(TAKE);
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    // ── Concurrencia: draft.save falla → se propaga sin compensar ──────────

    @Test
    void handle_draftSaveConflict_propagatesWithoutCompensating() {
        // S → D: net=+500 (refund)
        DraftEntity draft = completedDraftWithPick(USERNAME, GIVE, 6);
        LeagueEntity league = leagueWithMembers(new LeagueMember(USERNAME, LeagueRole.USER, 100));
        league.setSettings(LeagueSettings.builder().priceTierS(500).priceTierD(0).build());
        ClosedListEntity giveEntry = closedListEntry(GIVE, 6);
        giveEntry.setTier(Tier.S);
        ClosedListEntity takeEntry = closedListEntry(TAKE, 25);
        takeEntry.setTier(Tier.D);

        when(draftRepository.findLatestByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(TAKE, LEAGUE_ID))
                .thenReturn(Optional.of(takeEntry));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(GIVE, LEAGUE_ID))
                .thenReturn(Optional.of(giveEntry));
        doThrow(new OptimisticLockingFailureException("stale draft")).when(draftRepository).save(draft);

        assertThatThrownBy(() -> handler.handle(new SwapWithBenchCommand(LEAGUE_ID, USERNAME, GIVE, TAKE)))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Sin compensaciones manuales: el conflicto se propaga intacto para que la transacción
        // del mediator deshaga todas las escrituras y reintente el comando.
        verify(leagueRepository, times(1)).save(any());
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(SwapWithBenchCommand.class);
    }

    // --- helpers ---

    private DraftEntity draftWithStatus(DraftStatus status) {
        DraftEntity draft = new DraftEntity();
        draft.setId("draft-1");
        draft.setStatus(status);
        draft.setLeagueId(LEAGUE_ID);
        draft.setPicks(new ArrayList<>());
        draft.setTurnOrder(List.of(USERNAME));
        return draft;
    }

    private DraftEntity completedDraftWithPick(String username, String pokemon, int pokemonId) {
        DraftEntity draft = draftWithStatus(DraftStatus.COMPLETED);
        draft.getPicks().add(new DraftPick(username, pokemon, pokemonId, 1, Instant.now(), null, null));
        return draft;
    }

    private LeagueEntity leagueWithMembers(LeagueMember... members) {
        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setMembers(new ArrayList<>(List.of(members)));
        return league;
    }

    private ClosedListEntity closedListEntry(String name, int id) {
        ClosedListEntity entry = new ClosedListEntity();
        entry.setPokemonName(name);
        entry.setPokemonId(id);
        entry.setLeagueId(LEAGUE_ID);
        return entry;
    }

    private LeagueSettings settingsWithTierAPrice(int price) {
        return LeagueSettings.builder()
                .priceTierS(0).priceTierA(price).priceTierB(0).priceTierC(0).priceTierD(0)
                .build();
    }

    private ScheduleEntity scheduleWithPendingJornada() {
        Match match = new Match("mid1", "ash", "brock", null, MatchStatus.PENDING);
        Jornada jornada = new Jornada(1, new ArrayList<>(List.of(match)), "2026-06-06");
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId(LEAGUE_ID);
        schedule.setJornadas(new ArrayList<>(List.of(jornada)));
        return schedule;
    }
}

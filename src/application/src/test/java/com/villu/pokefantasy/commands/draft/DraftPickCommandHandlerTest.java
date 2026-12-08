package com.villu.pokefantasy.commands.draft;

import com.villu.pokefantasy.dto.ActivityEventType;
import com.villu.pokefantasy.dto.DraftConfig;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.Tier;
import com.villu.pokefantasy.repository.ActivityEventRepository;
import com.villu.pokefantasy.repository.ClosedListRepository;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.UserRepository;
import com.villu.pokefantasy.repository.entity.ActivityEventEntity;
import com.villu.pokefantasy.repository.entity.ClosedListEntity;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.UserEntity;
import org.assertj.core.groups.Tuple;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DraftPickCommandHandlerTest {

    @Mock private DraftRepository draftRepository;
    @Mock private ClosedListRepository closedListRepository;
    @Mock private UserRepository userRepository;
    @Mock private LeagueRepository leagueRepository;
    @Mock private ScheduleRepository scheduleRepository;
    @Mock private DraftTurnNotifier draftTurnNotifier;
    @Mock private ActivityEventRepository activityEventRepository;

    private DraftPickCommandHandler handler;

    private static final String LEAGUE_ID = "league-1";
    private static final String USERNAME = "ash";
    private static final String POKEMON = "pikachu";

    @BeforeEach
    void setUp() {
        DraftTurnService draftTurnService = new DraftTurnService();
        handler = new DraftPickCommandHandler(draftRepository, closedListRepository, userRepository,
                leagueRepository, draftTurnNotifier, draftTurnService,
                new DraftCompletionService(leagueRepository, scheduleRepository, activityEventRepository, draftTurnService,
                        com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(new com.villu.pokefantasy.commands.schedule.JornadaWindowService())));
    }

    @Test
    void handle_nullCommand_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void handle_blankUsername_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(new DraftPickCommand("  ", POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void handle_noActiveDraft_throwsIllegalState() {
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No hay ningún draft activo");
    }

    @Test
    void handle_notCurrentTurn_throwsIllegalState() {
        DraftEntity draft = activeDraft(List.of("brock", USERNAME), 0, 1, new ArrayList<>());
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No es tu turno");
    }

    @Test
    void handle_userNotFound_throwsIllegalArgument() {
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 1, new ArrayList<>());
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(null);

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No existe el usuario");
    }

    @Test
    void handle_maxPokemonsReached_throwsIllegalState() {
        List<DraftPick> picks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            picks.add(new DraftPick(USERNAME, "poke" + i, i, 1, Instant.now(), null, null));
        }
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 1, picks);
        UserEntity user = new UserEntity();
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        // No league stub → resolves to DEFAULT_MAX_TEAM_SIZE (10)

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("el máximo de");
    }

    @Test
    void handle_customMaxTeamSize_allowsMorePicksThanDefault() {
        // League configured with maxTeamSize=20 → 10 picks should NOT yet be the limit
        List<DraftPick> picks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            picks.add(new DraftPick(USERNAME, "poke" + i, i, 1, Instant.now(), null, null));
        }
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 11, picks);
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);

        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setSettings(LeagueSettings.builder().maxTeamSize(20).coinsPerWin(100).coinsPerLoss(50).build());

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        // Should succeed (10 picks < maxTeamSize 20)
        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        verify(draftRepository).save(draft);
    }

    @Test
    void handle_pokemonAlreadyPicked_throwsIllegalArgument() {
        List<DraftPick> picks = new ArrayList<>();
        picks.add(new DraftPick("brock", POKEMON, 25, 1, Instant.now(), null, null));
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 1, picks);
        UserEntity user = new UserEntity();
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ya lo ha elegido otro jugador");
    }

    @Test
    void handle_pokemonNotInClosedList_throwsIllegalArgument() {
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 1, new ArrayList<>());
        UserEntity user = new UserEntity();
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no está en el pool");
    }

    @Test
    void handle_draftSaveConflict_propagatesWithoutCompensating() {
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 1, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));
        doThrow(new OptimisticLockingFailureException("conflict"))
                .when(draftRepository).save(any());

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Sin compensaciones manuales: el conflicto se propaga intacto para que la transacción
        // del mediator deshaga todas las escrituras y reintente el comando.
        verify(draftRepository).save(draft);
    }

    @Test
    void handle_happyPath_addsPokemonAndAdvancesTurn() {
        DraftEntity draft = activeDraft(List.of(USERNAME, "brock"), 0, 1, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        // Draft saved with pick recorded and turn advanced
        ArgumentCaptor<DraftEntity> draftCaptor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(draftCaptor.capture());
        DraftEntity saved = draftCaptor.getValue();
        assertThat(saved.getPicks()).hasSize(1);
        assertThat(saved.getPicks().get(0).getUsername()).isEqualTo(USERNAME);
        assertThat(saved.getCurrentTurnIndex()).isEqualTo(1); // advanced to brock
        verify(draftTurnNotifier).notifyCurrentTurn(saved, null); // avisa a brock
    }

    @Test
    void handle_recordsPickInDraftHistory() {
        DraftEntity draft = activeDraft(List.of(USERNAME, "brock"), 0, 1, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<DraftEntity> captor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(captor.capture());
        DraftEntity saved = captor.getValue();

        // draftHistory recoge el pick original
        assertThat(saved.getDraftHistory()).hasSize(1);
        DraftPick historyEntry = saved.getDraftHistory().get(0);
        assertThat(historyEntry.getUsername()).isEqualTo(USERNAME);
        assertThat(historyEntry.getPokemonName()).isEqualTo(POKEMON);
        assertThat(historyEntry.getPokemonId()).isEqualTo(25);
        // Es una copia independiente, no el mismo objeto que el pick "vivo"
        assertThat(historyEntry).isNotSameAs(saved.getPicks().get(0));
    }

    @Test
    void handle_lastPickOfLastRound_setsStatusCompletedAndInitsDefaultSettings() {
        // 1 player, already at round 10 → next would exceed max so draft completes
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 10, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);
        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setSettings(null);

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<DraftEntity> captor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(DraftStatus.COMPLETED);
        verifyNoInteractions(draftTurnNotifier); // draft terminado: no le toca a nadie

        // Default settings initialised on the league
        ArgumentCaptor<LeagueEntity> leagueCaptor = ArgumentCaptor.forClass(LeagueEntity.class);
        verify(leagueRepository).save(leagueCaptor.capture());
        assertThat(leagueCaptor.getValue().getSettings()).isNotNull();
        assertThat(leagueCaptor.getValue().getSettings().getCoinsPerWin()).isEqualTo(100);
        assertThat(leagueCaptor.getValue().getSettings().getCoinsPerLoss()).isEqualTo(50);
    }

    @Test
    void handle_lastPickWithExistingSettings_doesNotOverwrite() {
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 10, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);
        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setSettings(LeagueSettings.builder().coinsPerWin(500).coinsPerLoss(0).build());

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        // findById is called but save is NOT (settings already present)
        verify(leagueRepository).findById(LEAGUE_ID);
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void handle_lastPickWithSeasonStartDate_datesEveryJornada() {
        // Sin fechas las jornadas no tienen cierre y el mercado queda abierto hasta que hay resultados
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 10, new ArrayList<>());
        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setSettings(LeagueSettings.builder().seasonStartDate("2026-10-10").build());

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(new UserEntity());
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(closedListEntry(POKEMON, 25)));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<ScheduleEntity> scheduleCaptor = ArgumentCaptor.forClass(ScheduleEntity.class);
        verify(scheduleRepository).save(scheduleCaptor.capture());
        assertThat(scheduleCaptor.getValue().getJornadas())
                .extracting(ScheduleEntity.Jornada::getStartDate)
                .containsExactly("2026-10-10", "2026-10-17");
    }

    @Test
    void handle_endOfRoundNotLastRound_incrementsRoundAndResetsIndex() {
        // 1 player, round 3 → completing round wraps to round 4
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 3, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<DraftEntity> captor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(captor.capture());
        DraftEntity saved = captor.getValue();
        assertThat(saved.getCurrentRound()).isEqualTo(4);
        assertThat(saved.getCurrentTurnIndex()).isZero();
        assertThat(saved.getStatus()).isEqualTo(DraftStatus.IN_PROGRESS);
    }

    @Test
    void handle_lastPick_generatesLeagueSchedule() {
        // 1 player, round 10 → advancing goes to round 11 which exceeds MAX → draft completes
        DraftEntity draft = activeDraft(List.of(USERNAME), 0, 10, new ArrayList<>());
        UserEntity user = new UserEntity();
        ClosedListEntity entry = closedListEntry(POKEMON, 25);
        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setSettings(null);

        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(user);
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(entry));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        // Schedule must be saved with jornadas for 2 players (2 jornadas total)
        ArgumentCaptor<ScheduleEntity> scheduleCaptor = ArgumentCaptor.forClass(ScheduleEntity.class);
        verify(scheduleRepository).save(scheduleCaptor.capture());
        ScheduleEntity savedSchedule = scheduleCaptor.getValue();
        assertThat(savedSchedule.getLeagueId()).isEqualTo(LEAGUE_ID);
        assertThat(savedSchedule.getJornadas()).isNotEmpty();
        // 1 player → BYE added → 2 players → 1 round per leg × 2 legs = 2 jornadas, but the
        // BYE match is excluded → 0 real matches per jornada (just 2 empty jornadas structure)
        // What matters is that the schedule is persisted for the league
        assertThat(savedSchedule.getJornadas()).hasSize(2);
        // Sin seasonStartDate configurada, las jornadas quedan sin fecha
        assertThat(savedSchedule.getJornadas()).allMatch(j -> j.getStartDate() == null);
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(DraftPickCommand.class);
    }

    // --- helpers ---

    private static final DraftConfig CONFIG = DraftConfig.builder()
            .budget(300).priceS(200).priceA(150).priceB(100).priceC(60).priceD(30).snake(false).build();

    private ClosedListEntity tiered(String name, int id, Tier tier) {
        ClosedListEntity entry = closedListEntry(name, id);
        entry.setTier(tier);
        return entry;
    }

    private static DraftPick paid(String user, String name, int price) {
        DraftPick p = new DraftPick(user, name, 1, 1, Instant.now(), null, null);
        p.setPrice(price);
        return p;
    }

    private DraftEntity budgetDraft(List<String> order, List<DraftPick> history) {
        DraftEntity draft = activeDraft(order, 0, 1, new ArrayList<>(history));
        draft.setDraftHistory(new ArrayList<>(history));
        draft.setConfig(CONFIG);
        return draft;
    }

    private LeagueEntity leagueOf(String... players) {
        LeagueEntity league = new LeagueEntity();
        league.setId(LEAGUE_ID);
        league.setSettings(LeagueSettings.builder().maxTeamSize(10).build());
        List<LeagueMember> members = new ArrayList<>();
        for (String p : players) members.add(new LeagueMember(p, LeagueRole.USER, 0));
        league.setMembers(members);
        return league;
    }

    @Test
    void handle_cannotAfford_throwsAndSavesNothing() {
        DraftEntity draft = budgetDraft(List.of(USERNAME, "brock"), List.of(paid(USERNAME, "mew", 200)));
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(new UserEntity());
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(leagueOf(USERNAME, "brock")));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(tiered(POKEMON, 25, Tier.A)));

        assertThatThrownBy(() -> handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No te llega: pikachu cuesta 150 y te quedan 100");
        verify(draftRepository, never()).save(any());
    }

    @Test
    void handle_priceEqualsRemaining_allowedAndPriceRecorded() {
        DraftEntity draft = budgetDraft(List.of(USERNAME, "brock"), List.of(paid(USERNAME, "mew", 200)));
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(new UserEntity());
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(leagueOf(USERNAME, "brock")));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(tiered(POKEMON, 25, Tier.B)));
        when(closedListRepository.findAllByLeagueId(LEAGUE_ID))
                .thenReturn(List.of(tiered(POKEMON, 25, Tier.B), tiered("abra", 63, Tier.D)));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<DraftEntity> captor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(captor.capture());
        DraftEntity saved = captor.getValue();
        assertThat(saved.getDraftHistory()).last().extracting(DraftPick::getPrice).isEqualTo(100);
        assertThat(saved.getPicks()).last().extracting(DraftPick::getPrice).isEqualTo(100);
        assertThat(saved.getCurrentTurnIndex()).isEqualTo(1); // brock
    }

    @Test
    void handle_nextPlayerCannotPay_isSkipped() {
        DraftEntity draft = budgetDraft(List.of(USERNAME, "brock", "misty"), List.of(paid("brock", "mew", 290)));
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(new UserEntity());
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(leagueOf(USERNAME, "brock", "misty")));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(tiered(POKEMON, 25, Tier.D)));
        when(closedListRepository.findAllByLeagueId(LEAGUE_ID))
                .thenReturn(List.of(tiered(POKEMON, 25, Tier.D), tiered("abra", 63, Tier.D)));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<DraftEntity> captor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(captor.capture());
        assertThat(captor.getValue().getCurrentTurnIndex()).isEqualTo(2); // brock (10 monedas) se salta
    }

    @Test
    void handle_lastPossiblePick_completesAndPaysLeftoverBudgets() {
        DraftEntity draft = budgetDraft(List.of(USERNAME, "brock"), List.of(paid("brock", "mew", 200)));
        LeagueEntity league = leagueOf(USERNAME, "brock");
        when(draftRepository.findActiveByLeagueId(LEAGUE_ID)).thenReturn(Optional.of(draft));
        when(userRepository.findByUsername(USERNAME)).thenReturn(new UserEntity());
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(closedListRepository.findByPokemonNameIgnoreCaseAndLeagueId(POKEMON, LEAGUE_ID))
                .thenReturn(Optional.of(tiered(POKEMON, 25, Tier.C)));
        when(closedListRepository.findAllByLeagueId(LEAGUE_ID)).thenReturn(List.of(tiered(POKEMON, 25, Tier.C)));

        handler.handle(new DraftPickCommand(USERNAME, POKEMON, LEAGUE_ID));

        ArgumentCaptor<DraftEntity> captor = ArgumentCaptor.forClass(DraftEntity.class);
        verify(draftRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(DraftStatus.COMPLETED);
        assertThat(league.getMembers()).extracting(LeagueMember::getCoinBalance).containsExactly(240, 100);
        verify(leagueRepository).save(league);
        ArgumentCaptor<ActivityEventEntity> events = ArgumentCaptor.forClass(ActivityEventEntity.class);
        verify(activityEventRepository, times(2)).save(events.capture());
        assertThat(events.getAllValues()).allMatch(e -> e.getType() == ActivityEventType.DRAFT_COINS);
        assertThat(events.getAllValues())
                .extracting(ActivityEventEntity::getActorUsername, ActivityEventEntity::getCoinsAmount)
                .containsExactly(Tuple.tuple(USERNAME, 240), Tuple.tuple("brock", 100));
        verify(scheduleRepository).save(any(ScheduleEntity.class));
    }

    private DraftEntity activeDraft(List<String> turnOrder, int turnIndex, int round, List<DraftPick> picks) {
        DraftEntity draft = new DraftEntity();
        draft.setId("draft-1");
        draft.setStatus(DraftStatus.IN_PROGRESS);
        draft.setTurnOrder(turnOrder);
        draft.setCurrentTurnIndex(turnIndex);
        draft.setCurrentRound(round);
        draft.setPicks(picks);
        draft.setLeagueId(LEAGUE_ID);
        return draft;
    }

    private ClosedListEntity closedListEntry(String name, int id) {
        ClosedListEntity entry = new ClosedListEntity();
        entry.setPokemonName(name);
        entry.setPokemonId(id);
        entry.setLeagueId(LEAGUE_ID);
        return entry;
    }
}

package com.villu.pokefantasy.team;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.commands.schedule.LineupWithdrawalService;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.exception.ForbiddenOperationException;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.ClosedListEntity;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamTransferServiceTest {

    private static final String LEAGUE = "l1";

    @Mock private DraftRepository draftRepository;
    @Mock private ScheduleRepository scheduleRepository;
    @Mock private LeagueRepository leagueRepository;
    @Mock private JornadaWindowService jornadaWindowService;
    @Mock private LineupWithdrawalService lineupWithdrawal;

    private TeamTransferService service;
    private DraftEntity draft;
    private LeagueEntity league;

    @BeforeEach
    void setUp() {
        service = new TeamTransferService(draftRepository, scheduleRepository, leagueRepository, com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(jornadaWindowService), lineupWithdrawal);
        draft = new DraftEntity();
        draft.setStatus(DraftStatus.COMPLETED);
        draft.setPicks(new ArrayList<>(List.of(
                new DraftPick("ash", "pikachu", 25, 1, Instant.EPOCH, null, null),
                new DraftPick("ash", "rattata", 19, 2, Instant.EPOCH, 300, null))));
        league = new LeagueEntity();
        league.setId(LEAGUE);
        league.setMembers(new ArrayList<>(List.of(new LeagueMember("ash", LeagueRole.USER, 100))));
    }

    private void marketData() {
        when(draftRepository.findLatestByLeagueId(LEAGUE)).thenReturn(Optional.of(draft));
        when(scheduleRepository.findByLeagueId(LEAGUE)).thenReturn(Optional.of(new ScheduleEntity()));
        when(leagueRepository.findById(LEAGUE)).thenReturn(Optional.of(league));
    }

    // ── openMarket ───────────────────────────────────────────────────────────

    @Test
    void openMarket_stealUsesStealWindow() {
        marketData();
        when(jornadaWindowService.isStealWindowOpen(any(), any())).thenReturn(true);

        TeamTransferService.Market market = service.openMarket(LEAGUE, TeamOperation.STEAL);

        assertThat(market.draft()).isSameAs(draft);
        assertThat(market.league()).isSameAs(league);
    }

    @ParameterizedTest
    @EnumSource(value = TeamOperation.class, names = {"TRADE", "SWAP", "BUY", "RELEASE"})
    void openMarket_othersUseSwapWindow_andReportClosedWindowWithTheirMessage(TeamOperation operation) {
        marketData();
        when(jornadaWindowService.isSwapWindowOpen(any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.openMarket(LEAGUE, operation))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(operation.windowClosedMessage);
    }

    @ParameterizedTest
    @EnumSource(TeamOperation.class)
    void openMarket_draftNotCompleted(TeamOperation operation) {
        draft.setStatus(DraftStatus.IN_PROGRESS);
        when(draftRepository.findLatestByLeagueId(LEAGUE)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.openMarket(LEAGUE, operation))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(operation.draftNotCompletedMessage);
    }

    @Test
    void openMarket_missingScheduleOrLeague() {
        when(draftRepository.findLatestByLeagueId(LEAGUE)).thenReturn(Optional.of(draft));
        when(scheduleRepository.findByLeagueId(LEAGUE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.openMarket(LEAGUE, TeamOperation.SWAP)).hasMessageContaining("aún no tiene calendario");

        when(scheduleRepository.findByLeagueId(LEAGUE)).thenReturn(Optional.of(new ScheduleEntity()));
        when(leagueRepository.findById(LEAGUE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.openMarket(LEAGUE, TeamOperation.SWAP))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Liga no encontrada");
    }

    // ── reglas ───────────────────────────────────────────────────────────────

    @Test
    void requireMember() {
        assertThat(service.requireMember(league, "ash").getCoinBalance()).isEqualTo(100);
        assertThatThrownBy(() -> service.requireMember(league, "gary")).isInstanceOf(ForbiddenOperationException.class);
    }

    // ── bloqueo hasta fin de jornada (regla real del calendario) ────────────

    /** Servicio con el {@link JornadaWindowService} real: el bloqueo se deriva del calendario. */
    private TeamTransferService withRealWindows() {
        return new TeamTransferService(draftRepository, scheduleRepository, leagueRepository, com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(new JornadaWindowService()), lineupWithdrawal);
    }

    private static ScheduleEntity.Jornada jornada(int round, MatchStatus... statuses) {
        List<ScheduleEntity.Match> matches = new ArrayList<>();
        for (int i = 0; i < statuses.length; i++) {
            matches.add(new ScheduleEntity.Match("m" + round + i, "ash", "brock",
                    statuses[i] == MatchStatus.COMPLETED ? "ash" : null, statuses[i]));
        }
        return new ScheduleEntity.Jornada(round, matches, null);
    }

    private static ScheduleEntity schedule(ScheduleEntity.Jornada... jornadas) {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setJornadas(new ArrayList<>(List.of(jornadas)));
        return schedule;
    }

    private DraftPick lockedThrough(Integer jornada) {
        DraftPick pick = draft.getPicks().getFirst();
        pick.setLockedThroughJornada(jornada);
        return pick;
    }

    // Los casos de la regla de bloqueo están en StandardRulesTest; aquí, que el servicio la usa.

    /** Mercado con la jornada 3 activa y las reglas del formato normal reales. */
    private TeamTransferService.Market marketAtJornada3() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.COMPLETED),
                jornada(3, MatchStatus.PENDING));
        return new TeamTransferService.Market(draft, league, schedule,
                com.villu.pokefantasy.league.format.FormatRulesFixtures.standard(new JornadaWindowService()).forLeague(league));
    }

    @Test
    void requireUnlocked_delegaEnLasReglas() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.PENDING));
        DraftPick pick = lockedThrough(2);
        pick.setPokemonName("Lapras");

        assertThatThrownBy(() -> withRealWindows().requireUnlocked(pick, league, schedule))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("'Lapras' está bloqueado hasta que termine la jornada 2.");
        assertThatCode(() -> withRealWindows().requireUnlocked(lockedThrough(1), league, schedule)).doesNotThrowAnyException();
    }

    @Test
    void isLocked_usaLasReglas() {
        ScheduleEntity schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.PENDING));
        assertThat(withRealWindows().isLocked(lockedThrough(2), league, schedule)).isTrue();
        assertThat(withRealWindows().isLocked(lockedThrough(1), league, schedule)).isFalse();
    }

    @Test
    void isLocked_sinCalendario_false() {
        assertThat(withRealWindows().isLocked(lockedThrough(2), league, null)).isFalse();
        assertThatCode(() -> withRealWindows().requireUnlocked(lockedThrough(2), league, null)).doesNotThrowAnyException();
    }

    // ── requireRoomInTeam ────────────────────────────────────────────────────

    @Test
    void requireRoomInTeam_conElEquipoLleno_da409ConTamanoYMaximo() {
        league.setSettings(com.villu.pokefantasy.dto.LeagueSettings.builder().maxTeamSize(2).build());

        assertThatThrownBy(() -> service.requireRoomInTeam(marketAtJornada3(), "ash", "Libera un Pokémon para robar."))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Tu equipo está lleno (2/2). Libera un Pokémon para robar.");
    }

    @Test
    void requireRoomInTeam_porEncimaDelMaximo_daElTamanoReal() {
        league.setSettings(com.villu.pokefantasy.dto.LeagueSettings.builder().maxTeamSize(1).build());

        assertThatThrownBy(() -> service.requireRoomInTeam(marketAtJornada3(), "ash", "Libera un Pokémon para robar."))
                .hasMessage("Tu equipo está lleno (2/1). Libera un Pokémon para robar.");
    }

    @Test
    void requireRoomInTeam_conHueco_noLanza() {
        league.setSettings(com.villu.pokefantasy.dto.LeagueSettings.builder().maxTeamSize(3).build());

        assertThatCode(() -> service.requireRoomInTeam(marketAtJornada3(), "ash", "x")).doesNotThrowAnyException();
    }

    @Test
    void requireRoomInTeam_sinMaxTeamSize_usa10() {
        for (int i = 0; i < 7; i++) draft.getPicks().add(new DraftPick("ash", "p" + i, i, 3, Instant.EPOCH, null, null));
        TeamTransferService.Market market = marketAtJornada3();
        assertThatCode(() -> service.requireRoomInTeam(market, "ash", "x")).doesNotThrowAnyException(); // 9

        draft.getPicks().add(new DraftPick("ash", "p9", 9, 3, Instant.EPOCH, null, null));
        assertThatThrownBy(() -> service.requireRoomInTeam(market, "ash", "x"))
                .hasMessage("Tu equipo está lleno (10/10). x");
    }

    @Test
    void charge() {
        LeagueMember ash = league.getMembers().getFirst();
        service.charge(ash, 60);
        assertThat(ash.getCoinBalance()).isEqualTo(40);

        assertThatThrownBy(() -> service.charge(ash, 41))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Necesitas 41 pero tienes 40");
        assertThat(ash.getCoinBalance()).isEqualTo(40);
    }

    @Test
    void requireOnBench() {
        assertThatCode(() -> service.requireOnBench(draft, "eevee")).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.requireOnBench(draft, "Pikachu"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no está en el banquillo");
    }

    // ── movimientos ──────────────────────────────────────────────────────────

    @Test
    void transfer_changesOwnerLocksAndKeepsCustomPrice() {
        DraftPick rattata = draft.getPicks().get(1);
        Instant now = Instant.parse("2026-09-25T10:00:00Z");

        rattata.setLockedUntil(now);

        service.transfer(marketAtJornada3(), rattata, "misty", now);

        assertThat(rattata.getUsername()).isEqualTo("misty");
        assertThat(rattata.getPickedAt()).isEqualTo(now);
        assertThat(rattata.getLockedThroughJornada()).isEqualTo(3);
        assertThat(rattata.getLockedUntil()).isNull();
        assertThat(rattata.getCustomStealPrice()).isEqualTo(300);
    }

    @Test
    void transfer_retiraLaAlineacionDelAnteriorDueño() {
        TeamTransferService.Market market = marketAtJornada3();

        service.transfer(market, draft.getPicks().get(1), "misty", Instant.now());

        verify(lineupWithdrawal).withdrawContaining(market.schedule(), LEAGUE, "ash", "rattata");
    }

    @Test
    void replaceWithBench_retiraLaDelQueSale() {
        TeamTransferService.Market market = marketAtJornada3();
        ClosedListEntity pidgey = new ClosedListEntity();
        pidgey.setPokemonName("pidgey");
        pidgey.setPokemonId(16);

        service.replaceWithBench(market, draft.getPicks().get(1), pidgey);

        verify(lineupWithdrawal).withdrawContaining(market.schedule(), LEAGUE, "ash", "rattata");
    }

    @Test
    void releaseToBench_retira() {
        TeamTransferService.Market market = marketAtJornada3();

        service.releaseToBench(market, draft.getPicks().getFirst());

        verify(lineupWithdrawal).withdrawContaining(market.schedule(), LEAGUE, "ash", "pikachu");
        assertThat(draft.ownedPokemonNames()).containsExactly("rattata");
    }

    @Test
    void benchMoves() {
        ClosedListEntity eevee = new ClosedListEntity();
        eevee.setPokemonName("eevee");
        eevee.setPokemonId(133);
        Instant now = Instant.now();

        TeamTransferService.Market market = marketAtJornada3();
        DraftPick bought = service.addFromBench(market, "ash", eevee, now);
        assertThat(bought.getRound()).isEqualTo(TeamTransferService.BENCH_PURCHASE_ROUND);
        assertThat(draft.getPicks()).contains(bought);
        assertThat(bought.getLockedThroughJornada()).isEqualTo(3);
        assertThat(bought.getLockedUntil()).isNull();

        DraftPick rattata = draft.getPicks().get(1);
        ClosedListEntity pidgey = new ClosedListEntity();
        pidgey.setPokemonName("pidgey");
        pidgey.setPokemonId(16);
        service.replaceWithBench(market, rattata, pidgey);
        DraftPick replaced = draft.getPicks().get(1);
        assertThat(replaced.getPokemonName()).isEqualTo("pidgey");
        assertThat(replaced.getUsername()).isEqualTo("ash");
        assertThat(replaced.getRound()).isEqualTo(2);
        assertThat(replaced.getCustomStealPrice()).isNull();
        assertThat(replaced.getLockedThroughJornada()).isEqualTo(3);
        assertThat(replaced.getLockedUntil()).isNull();

        service.releaseToBench(market, replaced);
        assertThat(draft.ownedPokemonNames()).containsExactlyInAnyOrder("pikachu", "eevee");
    }
}

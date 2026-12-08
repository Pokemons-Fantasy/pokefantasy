package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.exception.ForbiddenOperationException;
import com.villu.pokefantasy.league.LeagueAdminGuard;
import com.villu.pokefantasy.league.LeaguePushTokens;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UpdateLeagueFormatCommandHandlerTest {

    private static final String LEAGUE = "league-1";
    private static final String ADMIN = "ash";

    @Mock private LeagueAdminGuard leagueAdminGuard;
    @Mock private LeagueRepository leagueRepository;
    @Mock private ScheduleRepository scheduleRepository;
    @Mock private DraftRepository draftRepository;
    @Mock private LeaguePushTokens leaguePushTokens;
    @Mock private PushNotificationPort pushNotificationPort;

    private UpdateLeagueFormatCommandHandler handler;
    private LeagueEntity league;

    @BeforeEach
    void setUp() {
        handler = new UpdateLeagueFormatCommandHandler(leagueAdminGuard, leagueRepository, scheduleRepository, draftRepository,
                leaguePushTokens, pushNotificationPort);
        league = new LeagueEntity();
        league.setId(LEAGUE);
        league.setName("Kanto");
        league.setMembers(new ArrayList<>(List.of(new LeagueMember(ADMIN, LeagueRole.ADMIN, 0),
                new LeagueMember("misty", LeagueRole.USER, 0))));
        lenient().when(leagueAdminGuard.requireLeagueAdmin(LEAGUE, ADMIN)).thenReturn(league);
        lenient().when(scheduleRepository.findByLeagueId(LEAGUE)).thenReturn(Optional.empty());
    }

    private static LocalDate saturday(int weeksAhead) {
        return LocalDate.now(LEAGUE_ZONE).with(TemporalAdjusters.next(DayOfWeek.SATURDAY)).plusWeeks(weeksAhead);
    }

    private void express(LocalDate saturday) {
        league.setFormat(LeagueFormat.EXPRESS);
        league.setExpressWeekend(saturday.toString());
    }

    private ScheduleEntity scheduleWith(Match... matches) {
        ScheduleEntity schedule = new ScheduleEntity();
        schedule.setLeagueId(LEAGUE);
        schedule.setJornadas(new ArrayList<>(List.of(new Jornada(1, new ArrayList<>(List.of(matches)), null))));
        when(scheduleRepository.findByLeagueId(LEAGUE)).thenReturn(Optional.of(schedule));
        return schedule;
    }

    private static MatchLineup lineup() {
        return new MatchLineup(List.of("Pikachu"), null, List.of(), Instant.now());
    }

    @Test
    void sinFormato_400() {
        assertThatThrownBy(() -> handler.handle(new UpdateLeagueFormatCommand(LEAGUE, null, null, ADMIN)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Indica el formato de la liga.");
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void noAdmin_403() {
        when(leagueAdminGuard.requireLeagueAdmin(LEAGUE, "misty")).thenThrow(new ForbiddenOperationException("No"));
        assertThatThrownBy(() -> handler.handle(
                new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.STANDARD, null, "misty")))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void pasarAExpressAntesDelDraft_guarda() {
        handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(1).toString(), ADMIN));

        assertThat(league.getFormat()).isEqualTo(LeagueFormat.EXPRESS);
        assertThat(league.getExpressWeekend()).isEqualTo(saturday(1).toString());
        verify(leagueRepository).save(league);
    }

    @Test
    void pasarAExpress_findeInvalido_400() {
        assertThatThrownBy(() -> handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, null, ADMIN)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Elige el sábado del fin de semana del torneo.");
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void pasarANormal_borraElFinde() {
        express(saturday(1));

        handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.STANDARD, saturday(2).toString(), ADMIN));

        assertThat(league.getFormat()).isEqualTo(LeagueFormat.STANDARD);
        assertThat(league.getExpressWeekend()).isNull();
        verify(leagueRepository).save(league);
    }

    @Test
    void cambiarFormatoConCalendario_409() {
        scheduleWith(new Match("m1", ADMIN, "misty", null, MatchStatus.PENDING));

        assertThatThrownBy(() -> handler.handle(
                new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(1).toString(), ADMIN)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("El formato solo se puede cambiar hasta que termine el draft.");
        verify(leagueRepository, never()).save(any());
    }

    private void draftInProgress() {
        DraftEntity draft = new DraftEntity();
        draft.setStatus(DraftStatus.IN_PROGRESS);
        lenient().when(draftRepository.findLatestByLeagueId(LEAGUE)).thenReturn(Optional.of(draft));
    }

    /** El cierre del draft genera el calendario según el formato: cambiarlo a la vez daría uno de otro formato. */
    @Test
    void cambiarFormato_conDraftEnCurso_409() {
        draftInProgress();

        assertThatThrownBy(() -> handler.handle(
                new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(1).toString(), ADMIN)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No se puede cambiar el formato con el draft en curso.");
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void moverFinde_conDraftEnCurso_permitido() {
        express(saturday(1));
        draftInProgress();

        handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(2).toString(), ADMIN));

        assertThat(league.getExpressWeekend()).isEqualTo(saturday(2).toString());
        verify(leagueRepository).save(league);
    }

    @Test
    void moverFinde_conResultado_409() {
        express(saturday(1));
        scheduleWith(new Match("m1", ADMIN, "misty", ADMIN, MatchStatus.COMPLETED));

        assertThatThrownBy(() -> handler.handle(
                new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(2).toString(), ADMIN)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Solo se puede mover el torneo si no hay ningún resultado.");
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void moverFinde_borraAlineacionesYAvisa() {
        express(saturday(1));
        Match revealed = new Match("m1", ADMIN, "misty", null, MatchStatus.PENDING);
        revealed.setPlayer1Lineup(lineup());
        revealed.setPlayer2Lineup(lineup());
        Match blind = new Match("m2", "brock", "gary", null, MatchStatus.PENDING);
        blind.setPlayer1Lineup(lineup());
        ScheduleEntity schedule = scheduleWith(revealed, blind);
        when(leaguePushTokens.ofUsers(anyCollection())).thenReturn(List.of("t-lineups"));
        when(leaguePushTokens.ofMembersExcept(league, ADMIN)).thenReturn(List.of("t-members"));
        LocalDate newSaturday = saturday(2);

        handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, newSaturday.toString(), ADMIN));

        assertThat(revealed.getPlayer1Lineup()).isNull();
        assertThat(revealed.getPlayer2Lineup()).isNull();
        assertThat(blind.getPlayer1Lineup()).isNull();
        verify(scheduleRepository).save(schedule);
        assertThat(league.getExpressWeekend()).isEqualTo(newSaturday.toString());
        verify(leagueRepository).save(league);

        ArgumentCaptor<java.util.Collection<String>> users = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(leaguePushTokens).ofUsers(users.capture());
        assertThat(Set.copyOf(users.getValue())).containsExactlyInAnyOrder(ADMIN, "misty", "brock");
        ArgumentCaptor<PushMessage> lineupPush = ArgumentCaptor.forClass(PushMessage.class);
        verify(pushNotificationPort).send(eq(List.of("t-lineups")), lineupPush.capture());
        assertThat(lineupPush.getValue().title()).isEqualTo("Alineación anulada");
        assertThat(lineupPush.getValue().body()).isEqualTo("Se ha movido el torneo: vuelve a declarar tu alineación.");
        ArgumentCaptor<PushMessage> movedPush = ArgumentCaptor.forClass(PushMessage.class);
        verify(pushNotificationPort).send(eq(List.of("t-members")), movedPush.capture());
        assertThat(movedPush.getValue().title()).isEqualTo("Torneo movido");
        assertThat(movedPush.getValue().body()).isEqualTo(
                "Kanto: el torneo pasa al fin de semana del " + newSaturday.format(DateTimeFormatter.ofPattern("dd/MM")) + ".");
    }

    @Test
    void moverFinde_sinAlineaciones_soloAvisaDelCambio() {
        express(saturday(1));
        ScheduleEntity schedule = scheduleWith(new Match("m1", ADMIN, "misty", null, MatchStatus.PENDING));
        when(leaguePushTokens.ofMembersExcept(league, ADMIN)).thenReturn(List.of("t-members"));

        handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(2).toString(), ADMIN));

        verify(scheduleRepository, never()).save(schedule);
        verify(pushNotificationPort).send(eq(List.of("t-members")), any());
        verify(leaguePushTokens, never()).ofUsers(anyCollection());
    }

    @Test
    void mismoFinde_noTocaElCalendario() {
        express(saturday(1));
        Match match = new Match("m1", ADMIN, "misty", null, MatchStatus.PENDING);
        match.setPlayer1Lineup(lineup());
        scheduleWith(match);

        handler.handle(new UpdateLeagueFormatCommand(LEAGUE, LeagueFormat.EXPRESS, saturday(1).toString(), ADMIN));

        assertThat(match.getPlayer1Lineup()).isNotNull();
        verify(scheduleRepository, never()).save(any());
        verify(pushNotificationPort, never()).send(any(), any());
        verify(leagueRepository).save(league);
    }

    @Test
    void commandType() {
        assertThat(handler.commandType()).isEqualTo(UpdateLeagueFormatCommand.class);
    }
}

package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.league.LeaguePushTokens;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ExpressReminderServiceTest {

    private static final String SATURDAY = "2026-12-12";

    @Mock private LeaguePushTokens leaguePushTokens;
    @Mock private PushNotificationPort pushNotificationPort;

    private LeagueEntity league;
    private ScheduleEntity schedule;
    private Match pending;

    @BeforeEach
    void setUp() {
        league = new LeagueEntity();
        league.setId("l1");
        league.setName("Kanto");
        league.setFormat(LeagueFormat.EXPRESS);
        league.setExpressWeekend(SATURDAY);
        pending = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        schedule = new ScheduleEntity();
        schedule.setLeagueId("l1");
        schedule.setJornadas(new ArrayList<>(List.of(new Jornada(1, new ArrayList<>(List.of(pending,
                new Match("m2", "brock", "gary", "brock", MatchStatus.COMPLETED))), null))));
        lenient().when(leaguePushTokens.ofMembers(league)).thenReturn(List.of("t1"));
    }

    private ExpressReminderService at(LocalDateTime now) {
        return new ExpressReminderService(leaguePushTokens, pushNotificationPort,
                Clock.fixed(now.atZone(LEAGUE_ZONE).toInstant(), LEAGUE_ZONE));
    }

    private PushMessage sent() {
        ArgumentCaptor<PushMessage> message = ArgumentCaptor.forClass(PushMessage.class);
        verify(pushNotificationPort).send(eq(List.of("t1")), message.capture());
        return message.getValue();
    }

    @Test
    void inicio_elSabadoALas9() {
        ExpressReminderService early = at(LocalDateTime.of(2026, 12, 12, 8, 59));
        assertThat(early.isDue(league, schedule)).isFalse();
        assertThat(early.sendDue(league, schedule)).isFalse();

        ExpressReminderService nine = at(LocalDateTime.of(2026, 12, 12, 9, 0));
        assertThat(nine.isDue(league, schedule)).isTrue();
        assertThat(nine.sendDue(league, schedule)).isTrue();

        PushMessage message = sent();
        assertThat(message.title()).isEqualTo("Empieza el torneo");
        assertThat(message.body()).isEqualTo("Kanto: ya puedes declarar alineaciones y jugar hasta el domingo a las 23:59.");
        assertThat(schedule.getExpressStartReminderSentFor()).isEqualTo(SATURDAY);
        assertThat(nine.isDue(league, schedule)).isFalse();
        assertThat(nine.sendDue(league, schedule)).isFalse();
    }

    @Test
    void final_elDomingoALas21_conPendientes() {
        schedule.setExpressStartReminderSentFor(SATURDAY);
        assertThat(at(LocalDateTime.of(2026, 12, 13, 20, 59)).isDue(league, schedule)).isFalse();

        ExpressReminderService service = at(LocalDateTime.of(2026, 12, 13, 21, 0));
        assertThat(service.sendDue(league, schedule)).isTrue();

        PushMessage message = sent();
        assertThat(message.title()).isEqualTo("⏰ Quedan 3 h de torneo");
        assertThat(message.body()).isEqualTo("Kanto: el torneo acaba hoy a las 23:59.");
        assertThat(schedule.getExpressEndReminderSentFor()).isEqualTo(SATURDAY);
        assertThat(service.isDue(league, schedule)).isFalse();
    }

    @Test
    void final_sinPendientes_noAvisa() {
        schedule.setExpressStartReminderSentFor(SATURDAY);
        pending.setStatus(MatchStatus.COMPLETED);

        ExpressReminderService service = at(LocalDateTime.of(2026, 12, 13, 22, 0));
        assertThat(service.isDue(league, schedule)).isFalse();
        assertThat(service.sendDue(league, schedule)).isFalse();
        verify(pushNotificationPort, never()).send(any(), any());
    }

    @Test
    void trasElTorneo_nada() {
        ExpressReminderService service = at(LocalDateTime.of(2026, 12, 14, 0, 0));
        assertThat(service.isDue(league, schedule)).isFalse();
        assertThat(service.sendDue(league, schedule)).isFalse();
        verify(pushNotificationPort, never()).send(any(), any());
    }

    @Test
    void moverFinde_reactivaLosAvisos() {
        schedule.setExpressStartReminderSentFor("2026-12-05");
        schedule.setExpressEndReminderSentFor("2026-12-05");

        assertThat(at(LocalDateTime.of(2026, 12, 12, 10, 0)).sendDue(league, schedule)).isTrue();

        assertThat(sent().title()).isEqualTo("Empieza el torneo");
        assertThat(schedule.getExpressStartReminderSentFor()).isEqualTo(SATURDAY);
        assertThat(schedule.getExpressEndReminderSentFor()).isEqualTo("2026-12-05");
    }
}

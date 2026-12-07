package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.league.LeaguePushTokens;
import com.villu.pokefantasy.league.format.ExpressWeekend;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

/**
 * Avisos por push del torneo de una liga express, a todos los miembros y solo mientras dura: el sábado a las 9:00
 * ("Empieza el torneo") y el domingo a las 21:00 si queda algún partido sin resultado. Una vez por fin de semana:
 * el calendario apunta el sábado del que ya avisó, así que mover el torneo los vuelve a activar.
 */
@Service
public class ExpressReminderService {

    private static final LocalTime START_AT = LocalTime.of(9, 0);
    private static final LocalTime END_AT = LocalTime.of(21, 0);

    private final LeaguePushTokens leaguePushTokens;
    private final PushNotificationPort pushNotificationPort;
    private final Clock clock;

    @Autowired
    public ExpressReminderService(LeaguePushTokens leaguePushTokens, PushNotificationPort pushNotificationPort) {
        this(leaguePushTokens, pushNotificationPort, Clock.system(LEAGUE_ZONE));
    }

    ExpressReminderService(LeaguePushTokens leaguePushTokens, PushNotificationPort pushNotificationPort, Clock clock) {
        this.leaguePushTokens = leaguePushTokens;
        this.pushNotificationPort = pushNotificationPort;
        this.clock = clock;
    }

    public boolean isDue(LeagueEntity league, ScheduleEntity schedule) {
        ExpressWeekend weekend = ExpressWeekend.of(league.getExpressWeekend());
        return startDue(weekend, schedule) || endDue(weekend, schedule);
    }

    /** Envía los avisos pendientes y los marca en el calendario (sin guardar). */
    public boolean sendDue(LeagueEntity league, ScheduleEntity schedule) {
        ExpressWeekend weekend = ExpressWeekend.of(league.getExpressWeekend());
        boolean start = startDue(weekend, schedule);
        boolean end = endDue(weekend, schedule);
        if (start) {
            pushNotificationPort.send(leaguePushTokens.ofMembers(league), PushMessage.schedule(league.getId(),
                    "Empieza el torneo", league.getName()
                            + ": ya puedes declarar alineaciones y jugar hasta el domingo a las 23:59."));
            schedule.setExpressStartReminderSentFor(league.getExpressWeekend());
        }
        if (end) {
            pushNotificationPort.send(leaguePushTokens.ofMembers(league), PushMessage.schedule(league.getId(),
                    "⏰ Quedan 3 h de torneo", league.getName() + ": el torneo acaba hoy a las 23:59."));
            schedule.setExpressEndReminderSentFor(league.getExpressWeekend());
        }
        return start || end;
    }

    private boolean startDue(ExpressWeekend weekend, ScheduleEntity schedule) {
        return inWindow(weekend, weekend.saturday().atTime(START_AT))
                && !Objects.equals(weekend.saturday().toString(), schedule.getExpressStartReminderSentFor());
    }

    private boolean endDue(ExpressWeekend weekend, ScheduleEntity schedule) {
        return inWindow(weekend, weekend.saturday().plusDays(1).atTime(END_AT))
                && !Objects.equals(weekend.saturday().toString(), schedule.getExpressEndReminderSentFor())
                && schedule.getJornadas() != null
                && schedule.getJornadas().stream().flatMap(j -> j.getMatches().stream())
                        .anyMatch(m -> m.getStatus() == MatchStatus.PENDING);
    }

    private boolean inWindow(ExpressWeekend weekend, LocalDateTime from) {
        LocalDateTime now = LocalDateTime.now(clock);
        return !now.isBefore(from) && now.isBefore(weekend.end());
    }
}

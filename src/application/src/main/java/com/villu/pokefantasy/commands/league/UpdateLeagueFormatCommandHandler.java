package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.league.LeagueAdminGuard;
import com.villu.pokefantasy.league.LeaguePushTokens;
import com.villu.pokefantasy.league.format.ExpressWeekend;
import com.villu.pokefantasy.mediator.CommandHandler;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

/**
 * Cambia el formato de la liga (solo hasta que termine el draft, es decir, mientras no haya calendario) o el fin de
 * semana de una liga express. Con calendario, el torneo solo se mueve si no hay ningún resultado, y se borran las
 * alineaciones declaradas porque las del fin de semana anterior ya no valen.
 */
@Service
public class UpdateLeagueFormatCommandHandler implements CommandHandler<UpdateLeagueFormatCommand, Void> {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");

    private final LeagueAdminGuard leagueAdminGuard;
    private final LeagueRepository leagueRepository;
    private final ScheduleRepository scheduleRepository;
    private final DraftRepository draftRepository;
    private final LeaguePushTokens leaguePushTokens;
    private final PushNotificationPort pushNotificationPort;

    public UpdateLeagueFormatCommandHandler(LeagueAdminGuard leagueAdminGuard, LeagueRepository leagueRepository,
                                            ScheduleRepository scheduleRepository, DraftRepository draftRepository,
                                            LeaguePushTokens leaguePushTokens,
                                            PushNotificationPort pushNotificationPort) {
        this.leagueAdminGuard = leagueAdminGuard;
        this.leagueRepository = leagueRepository;
        this.scheduleRepository = scheduleRepository;
        this.draftRepository = draftRepository;
        this.leaguePushTokens = leaguePushTokens;
        this.pushNotificationPort = pushNotificationPort;
    }

    @Override
    public Void handle(UpdateLeagueFormatCommand command) {
        LeagueEntity league = leagueAdminGuard.requireLeagueAdmin(command.leagueId(), command.requestingUsername());
        if (command.format() == null) {
            throw new IllegalArgumentException("Indica el formato de la liga.");
        }
        LeagueFormat current = league.isExpress() ? LeagueFormat.EXPRESS : LeagueFormat.STANDARD;
        // El cierre del draft genera el calendario del formato que haya: cambiarlo a la vez daría uno del otro.
        if (command.format() != current && draftRepository.findLatestByLeagueId(league.getId())
                .map(d -> d.getStatus() == DraftStatus.IN_PROGRESS).orElse(false)) {
            throw new IllegalStateException("No se puede cambiar el formato con el draft en curso.");
        }
        Optional<ScheduleEntity> schedule = scheduleRepository.findByLeagueId(league.getId());
        if (command.format() != current && schedule.isPresent()) {
            throw new IllegalStateException("El formato solo se puede cambiar hasta que termine el draft.");
        }

        if (command.format() == LeagueFormat.EXPRESS) {
            String weekend = ExpressWeekend.requireValid(command.expressWeekend(), LocalDate.now(LEAGUE_ZONE))
                    .saturday().toString();
            if (schedule.isPresent() && !weekend.equals(league.getExpressWeekend())) {
                moveTournament(league, schedule.get(), weekend, command.requestingUsername());
            }
            league.setExpressWeekend(weekend);
        } else {
            league.setExpressWeekend(null);
        }
        league.setFormat(command.format());
        leagueRepository.save(league);
        return null;
    }

    private void moveTournament(LeagueEntity league, ScheduleEntity schedule, String weekend, String admin) {
        List<Match> matches = matches(schedule).toList();
        if (matches.stream().anyMatch(m -> m.getStatus() == MatchStatus.COMPLETED)) {
            throw new IllegalStateException("Solo se puede mover el torneo si no hay ningún resultado.");
        }
        Set<String> lostLineup = new LinkedHashSet<>();
        for (Match match : matches) {
            if (match.getStatus() != MatchStatus.PENDING) continue;
            if (match.getPlayer1Lineup() != null) lostLineup.add(match.getPlayer1());
            if (match.getPlayer2Lineup() != null) lostLineup.add(match.getPlayer2());
            match.setPlayer1Lineup(null);
            match.setPlayer2Lineup(null);
        }
        if (!lostLineup.isEmpty()) {
            scheduleRepository.save(schedule);
            pushNotificationPort.send(leaguePushTokens.ofUsers(lostLineup), PushMessage.schedule(league.getId(),
                    "Alineación anulada", "Se ha movido el torneo: vuelve a declarar tu alineación."));
        }
        pushNotificationPort.send(leaguePushTokens.ofMembersExcept(league, admin), PushMessage.schedule(league.getId(),
                "Torneo movido", league.getName() + ": el torneo pasa al fin de semana del "
                        + DAY.format(LocalDate.parse(weekend)) + "."));
    }

    private static Stream<Match> matches(ScheduleEntity schedule) {
        return schedule.getJornadas() == null ? Stream.empty()
                : schedule.getJornadas().stream().flatMap(j -> j.getMatches().stream());
    }

    @Override
    public Class<UpdateLeagueFormatCommand> commandType() {
        return UpdateLeagueFormatCommand.class;
    }
}

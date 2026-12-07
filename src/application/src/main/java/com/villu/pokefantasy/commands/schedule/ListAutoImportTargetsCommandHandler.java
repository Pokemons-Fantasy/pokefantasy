package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.commands.schedule.replay.AutoImportTarget;
import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.league.format.LeagueFormatRulesResolver;
import com.villu.pokefantasy.mediator.CommandHandler;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.UserRepository;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.UserEntity;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

/**
 * Partidos que el import automático intenta registrar: los candidatos de cada liga del formato pedido (según su
 * {@code LeagueFormatRules}) con los dos jugadores con Showdown vinculado. Las ligas normales se recorren todas; de
 * las express solo las que están en juego o en su plazo de replays (sábado hoy, ayer o anteayer).
 */
@Service
public class ListAutoImportTargetsCommandHandler implements CommandHandler<ListAutoImportTargetsCommand, List<AutoImportTarget>> {

    private final ScheduleRepository scheduleRepository;
    private final LeagueRepository leagueRepository;
    private final UserRepository userRepository;
    private final LeagueFormatRulesResolver rulesResolver;

    public ListAutoImportTargetsCommandHandler(ScheduleRepository scheduleRepository, LeagueRepository leagueRepository,
                                               UserRepository userRepository, LeagueFormatRulesResolver rulesResolver) {
        this.scheduleRepository = scheduleRepository;
        this.leagueRepository = leagueRepository;
        this.userRepository = userRepository;
        this.rulesResolver = rulesResolver;
    }

    @Override
    public List<AutoImportTarget> handle(ListAutoImportTargetsCommand command) {
        List<AutoImportTarget> targets = new ArrayList<>();
        if (command.format() == LeagueFormat.EXPRESS) {
            LocalDate today = LocalDate.now(LEAGUE_ZONE);
            List<String> saturdays = List.of(today.toString(), today.minusDays(1).toString(),
                    today.minusDays(2).toString());
            for (LeagueEntity league : leagueRepository.findExpressInPlay(saturdays)) {
                scheduleRepository.findByLeagueId(league.getId())
                        .ifPresent(schedule -> addTargets(league, schedule, targets));
            }
            return targets;
        }
        for (ScheduleEntity schedule : scheduleRepository.findAll()) {
            leagueRepository.findById(schedule.getLeagueId())
                    .filter(league -> !league.isExpress())
                    .ifPresent(league -> addTargets(league, schedule, targets));
        }
        return targets;
    }

    private void addTargets(LeagueEntity league, ScheduleEntity schedule, List<AutoImportTarget> targets) {
        List<Match> pending = rulesResolver.forLeague(league).autoImportCandidates(schedule, league.getSettings());
        if (pending.isEmpty()) {
            return;
        }
        // findByUsernames solo trae nombre, avatar y showdownName (se fija junto a showdownId al vincular).
        Set<String> linked = userRepository.findByUsernames(pending.stream()
                        .flatMap(m -> Stream.of(m.getPlayer1(), m.getPlayer2())).collect(Collectors.toSet()))
                .stream().filter(u -> u.getShowdownName() != null).map(UserEntity::getName).collect(Collectors.toSet());
        pending.stream()
                .filter(m -> linked.contains(m.getPlayer1()) && linked.contains(m.getPlayer2()))
                .forEach(m -> targets.add(new AutoImportTarget(league.getId(), m.getId())));
    }

    @Override
    public Class<ListAutoImportTargetsCommand> commandType() {
        return ListAutoImportTargetsCommand.class;
    }
}

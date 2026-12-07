package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.commands.schedule.replay.AutoImportTarget;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Partidos pendientes de la jornada activa de cada liga, con fecha y el mercado ya cerrado, y los dos
 * jugadores con Showdown vinculado: los que el import automático intenta registrar.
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
        for (ScheduleEntity schedule : scheduleRepository.findAll()) {
            LeagueEntity league = leagueRepository.findById(schedule.getLeagueId()).orElse(null);
            if (league == null) {
                continue;
            }
            List<Match> pending = rulesResolver.forLeague(league).autoImportCandidates(schedule, league.getSettings());
            if (pending.isEmpty()) {
                continue;
            }
            // findByUsernames solo trae nombre, avatar y showdownName (se fija junto a showdownId al vincular).
            Set<String> linked = userRepository.findByUsernames(pending.stream()
                            .flatMap(m -> Stream.of(m.getPlayer1(), m.getPlayer2())).collect(Collectors.toSet()))
                    .stream().filter(u -> u.getShowdownName() != null).map(UserEntity::getName).collect(Collectors.toSet());
            pending.stream()
                    .filter(m -> linked.contains(m.getPlayer1()) && linked.contains(m.getPlayer2()))
                    .forEach(m -> targets.add(new AutoImportTarget(league.getId(), m.getId())));
        }
        return targets;
    }

    @Override
    public Class<ListAutoImportTargetsCommand> commandType() {
        return ListAutoImportTargetsCommand.class;
    }
}

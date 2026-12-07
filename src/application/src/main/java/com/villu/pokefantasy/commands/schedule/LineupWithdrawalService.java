package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.UserRepository;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import com.villu.pokefantasy.repository.entity.UserEntity;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Una alineación sin revelar no puede llevar un Pokémon que su dueño ya no tiene (robo, trade, swap o liberación):
 * se retira y se avisa al dueño para que la vuelva a declarar. Las reveladas no se tocan: sus Pokémon no se pueden
 * mover mientras las protejan las reglas del formato. En el formato normal no llega a pasar (se declara con el
 * mercado cerrado).
 */
@Service
public class LineupWithdrawalService {

    private final ScheduleRepository scheduleRepository;
    private final UserRepository userRepository;
    private final PushNotificationPort pushNotificationPort;

    public LineupWithdrawalService(ScheduleRepository scheduleRepository, UserRepository userRepository,
                                   PushNotificationPort pushNotificationPort) {
        this.scheduleRepository = scheduleRepository;
        this.userRepository = userRepository;
        this.pushNotificationPort = pushNotificationPort;
    }

    /** {@code owner} pierde {@code pokemonName}: retira sus alineaciones sin revelar que lo llevan; guarda y avisa. */
    public void withdrawContaining(ScheduleEntity schedule, String leagueId, String owner, String pokemonName) {
        if (schedule == null || schedule.getJornadas() == null) {
            return;
        }
        List<Match> withdrawn = new ArrayList<>();
        schedule.getJornadas().stream()
                .filter(j -> j.getMatches() != null)
                .flatMap(j -> j.getMatches().stream())
                .filter(m -> m.getStatus() == MatchStatus.PENDING && !m.lineupsRevealed())
                .forEach(m -> {
                    if (owner.equals(m.getPlayer1()) && contains(m.getPlayer1Lineup(), pokemonName)) {
                        m.setPlayer1Lineup(null);
                        withdrawn.add(m);
                    } else if (owner.equals(m.getPlayer2()) && contains(m.getPlayer2Lineup(), pokemonName)) {
                        m.setPlayer2Lineup(null);
                        withdrawn.add(m);
                    }
                });
        if (withdrawn.isEmpty()) {
            return;
        }
        scheduleRepository.save(schedule);

        UserEntity user = userRepository.findByUsername(owner);
        // Sin tokens (o con el campo a null) simplemente no se avisa.
        if (user == null || user.getFcmTokens() == null || user.getFcmTokens().isEmpty()) {
            return;
        }
        for (Match match : withdrawn) {
            pushNotificationPort.send(user.getFcmTokens(), PushMessage.lineups(leagueId, match.getId(),
                    "Alineación anulada", "Ya no tienes a " + pokemonName + ": vuelve a declarar tu alineación."));
        }
    }

    private static boolean contains(MatchLineup lineup, String pokemonName) {
        return lineup != null && lineup.getPokemonNames() != null
                && lineup.getPokemonNames().stream().anyMatch(pokemonName::equalsIgnoreCase);
    }
}

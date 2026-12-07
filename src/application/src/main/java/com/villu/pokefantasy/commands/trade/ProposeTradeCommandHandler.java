package com.villu.pokefantasy.commands.trade;

import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.TradeStatus;
import com.villu.pokefantasy.mediator.CommandHandler;
import com.villu.pokefantasy.team.TeamTransferService;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.TradeRepository;
import com.villu.pokefantasy.repository.UserRepository;
import com.villu.pokefantasy.repository.entity.UserEntity;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.TradeEntity;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class ProposeTradeCommandHandler implements CommandHandler<ProposeTradeCommand, String> {

    private final TradeRepository tradeRepository;
    private final DraftRepository draftRepository;
    private final LeagueRepository leagueRepository;
    private final ScheduleRepository scheduleRepository;
    private final UserRepository userRepository;
    private final PushNotificationPort pushNotificationPort;
    private final TeamTransferService teamTransferService;

    public ProposeTradeCommandHandler(TradeRepository tradeRepository,
                                      DraftRepository draftRepository,
                                      LeagueRepository leagueRepository,
                                      ScheduleRepository scheduleRepository,
                                      UserRepository userRepository,
                                      PushNotificationPort pushNotificationPort,
                                      TeamTransferService teamTransferService) {
        this.tradeRepository = tradeRepository;
        this.draftRepository = draftRepository;
        this.leagueRepository = leagueRepository;
        this.scheduleRepository = scheduleRepository;
        this.userRepository = userRepository;
        this.pushNotificationPort = pushNotificationPort;
        this.teamTransferService = teamTransferService;
    }

    @Override
    public String handle(ProposeTradeCommand command) {
        String leagueId = command.leagueId();
        String proposer = command.proposer().trim();
        String responder = command.responder().trim();
        String proposerPokemonName = command.proposerPokemonName().trim();
        String responderPokemonName = command.responderPokemonName().trim();
        int coinsOffered = command.coinsOffered();

        if (proposer.equalsIgnoreCase(responder)) {
            throw new IllegalArgumentException("No puedes proponerte un intercambio a ti mismo");
        }
        if (coinsOffered < 0) {
            throw new IllegalArgumentException("Las monedas ofrecidas no pueden ser negativas.");
        }

        DraftEntity draft = draftRepository.findLatestByLeagueId(leagueId)
                .filter(d -> d.getStatus() == DraftStatus.COMPLETED)
                .orElseThrow(() -> new IllegalStateException(
                        "Los intercambios solo se pueden hacer con el draft completado"));

        LeagueEntity league = leagueRepository.findById(leagueId)
                .orElseThrow(() -> new IllegalArgumentException("Liga no encontrada"));

        LeagueMember proposerMember = findMember(league, proposer);
        findMember(league, responder); // valida que el responder es miembro

        DraftPick proposerPick = findPick(draft, proposer, proposerPokemonName);
        DraftPick responderPick = findPick(draft, responder, responderPokemonName);

        // Proponer no exige ventana, pero sí que ninguno de los dos siga bloqueado (sin calendario: nada lo está)
        ScheduleEntity schedule = scheduleRepository.findByLeagueId(leagueId).orElse(null);
        teamTransferService.requireUnlocked(proposerPick, league, schedule);
        teamTransferService.requireUnlocked(responderPick, league, schedule);

        if (proposerMember.getCoinBalance() < coinsOffered) {
            throw new IllegalStateException("No tienes suficientes monedas para esta oferta. Necesitas "
                    + coinsOffered + " pero tienes " + proposerMember.getCoinBalance() + ".");
        }

        TradeEntity trade = TradeEntity.builder()
                .leagueId(leagueId)
                .proposer(proposer)
                .responder(responder)
                .proposerPokemonName(proposerPick.getPokemonName())
                .proposerPokemonId(proposerPick.getPokemonId())
                .responderPokemonName(responderPick.getPokemonName())
                .responderPokemonId(responderPick.getPokemonId())
                .coinsOffered(coinsOffered)
                .status(TradeStatus.PENDING)
                .createdAt(Instant.now())
                .build();
        TradeEntity saved = tradeRepository.save(trade);
        UserEntity responderUser = userRepository.findByUsername(responder);
        if (responderUser != null && !responderUser.getFcmTokens().isEmpty()) {
            pushNotificationPort.send(
                    responderUser.getFcmTokens(),
                    PushMessage.teams(leagueId, "Propuesta de intercambio",
                            proposer + " quiere intercambiar " + trade.getProposerPokemonName()
                                    + " por tu " + trade.getResponderPokemonName()));
        }
        return saved.getId();
    }

    private LeagueMember findMember(LeagueEntity league, String username) {
        return league.getMembers().stream()
                .filter(m -> username.equalsIgnoreCase(m.getUsername()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(username + " no es miembro de la liga"));
    }

    private DraftPick findPick(DraftEntity draft, String username, String pokemonName) {
        return draft.getPicks().stream()
                .filter(p -> username.equalsIgnoreCase(p.getUsername())
                        && pokemonName.equalsIgnoreCase(p.getPokemonName()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "'" + pokemonName + "' no está en el equipo de " + username));
    }

    @Override
    public Class<ProposeTradeCommand> commandType() {
        return ProposeTradeCommand.class;
    }
}

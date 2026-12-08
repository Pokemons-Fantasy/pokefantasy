package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.league.LeagueMembershipGuard;
import com.villu.pokefantasy.league.format.LeagueFormatRules;
import com.villu.pokefantasy.league.format.LeagueFormatRulesResolver;
import com.villu.pokefantasy.league.format.MarketWindow;
import com.villu.pokefantasy.mediator.CommandHandler;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import com.villu.pokefantasy.response.ScheduleResponse;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class GetScheduleCommandHandler implements CommandHandler<GetScheduleCommand, ScheduleResponse> {

    private final ScheduleRepository scheduleRepository;
    private final LeagueRepository leagueRepository;
    private final LeagueFormatRulesResolver rulesResolver;
    private final LeagueMembershipGuard leagueMembershipGuard;

    public GetScheduleCommandHandler(ScheduleRepository scheduleRepository,
                                     LeagueRepository leagueRepository,
                                     LeagueFormatRulesResolver rulesResolver,
                                     LeagueMembershipGuard leagueMembershipGuard) {
        this.scheduleRepository = scheduleRepository;
        this.leagueRepository = leagueRepository;
        this.rulesResolver = rulesResolver;
        this.leagueMembershipGuard = leagueMembershipGuard;
    }

    @Override
    public ScheduleResponse handle(GetScheduleCommand command) {
        leagueMembershipGuard.requireMember(command.leagueId(), command.requestingUsername());

        Optional<ScheduleEntity> maybeSchedule = scheduleRepository.findByLeagueId(command.leagueId());
        if (maybeSchedule.isEmpty()) {
            return null;
        }
        LeagueEntity league = leagueRepository.findById(command.leagueId()).orElse(null);
        LeagueSettings settings = league != null ? league.getSettings() : null;
        ScheduleResponse response = toResponse(maybeSchedule.get(), rulesResolver.forLeague(league), settings,
                command.requestingUsername());
        boolean express = league != null && league.isExpress();
        response.setFormat(express ? LeagueFormat.EXPRESS : LeagueFormat.STANDARD);
        response.setExpressWeekend(express ? league.getExpressWeekend() : null);
        return response;
    }

    private ScheduleResponse toResponse(ScheduleEntity entity, LeagueFormatRules rules, LeagueSettings settings,
                                        String viewer) {
        List<ScheduleResponse.JornadaResponse> jornadas = entity.getJornadas() == null
                ? List.of()
                : entity.getJornadas().stream()
                        .map(j -> {
                            boolean periodOpen = rules.isLineupOpen(entity, j, settings);
                            boolean periodPending = rules.isLineupPending(entity, j, settings);
                            return ScheduleResponse.JornadaResponse.builder()
                                    .roundNumber(j.getRoundNumber())
                                    .startDate(j.getStartDate())
                                    .stealDeadline(rules.marketDeadline(j, settings, MarketWindow.STEAL)
                                            .map(LocalDateTime::toString).orElse(null))
                                    .swapDeadline(rules.marketDeadline(j, settings, MarketWindow.SWAP)
                                            .map(LocalDateTime::toString).orElse(null))
                                    .lineupOpensAt(rules.lineupOpensAt(j, settings)
                                            .map(LocalDateTime::toString).orElse(null))
                                    .shiftable(rules.isShiftable(entity, j))
                                    .matches(j.getMatches() == null ? List.of() :
                                            j.getMatches().stream()
                                                    .map(m -> toMatch(entity, j, m, settings, viewer, periodOpen,
                                                            periodPending, rules))
                                                    .collect(Collectors.toList()))
                                    .build();
                        })
                        .collect(Collectors.toList());

        return ScheduleResponse.builder()
                .leagueId(entity.getLeagueId())
                .jornadas(jornadas)
                .stealWindowOpen(rules.isMarketOpen(entity, settings, MarketWindow.STEAL))
                .swapWindowOpen(rules.isMarketOpen(entity, settings, MarketWindow.SWAP))
                .seasonStarted(rules.hasSeasonStarted(entity, settings))
                .build();
    }

    /**
     * {@code periodOpen}: la jornada del partido admite declarar alineaciones ahora; {@code periodPending}: las
     * admitirá cuando cierre su mercado. Con el periodo abierto, las reglas aún pueden impedir declarar (en express,
     * revelar antes del sábado o con otro revelado protegido): entonces {@code lineupOpen} es false y va el motivo.
     */
    private static ScheduleResponse.MatchResponse toMatch(ScheduleEntity schedule, Jornada jornada, Match m,
                                                          LeagueSettings settings, String viewer, boolean periodOpen,
                                                          boolean periodPending, LeagueFormatRules rules) {
        boolean revealed = m.lineupsRevealed();
        boolean player = viewer.equals(m.getPlayer1()) || viewer.equals(m.getPlayer2());
        boolean declarable = player && !revealed && m.getStatus() == MatchStatus.PENDING;
        String blockedReason = declarable && periodOpen
                ? rules.lineupBlockedReason(schedule, jornada, m, settings, viewer).orElse(null)
                : null;
        return ScheduleResponse.MatchResponse.builder()
                .id(m.getId())
                .player1(m.getPlayer1())
                .player2(m.getPlayer2())
                .winnerUsername(m.getWinnerUsername())
                .status(m.getStatus())
                .winnerScore(m.getWinnerScore())
                .loserScore(m.getLoserScore())
                .player1LineupSubmitted(m.getPlayer1Lineup() != null)
                .player2LineupSubmitted(m.getPlayer2Lineup() != null)
                .player1Lineup(revealed || viewer.equals(m.getPlayer1()) ? toLineup(m.getPlayer1Lineup()) : null)
                .player2Lineup(revealed || viewer.equals(m.getPlayer2()) ? toLineup(m.getPlayer2Lineup()) : null)
                .lineupOpen(declarable && periodOpen && blockedReason == null)
                .lineupBlockedReason(blockedReason)
                .lineupPending(declarable && periodPending)
                .replayIds(m.getReplayIds())
                .importWarnings(m.getImportWarnings())
                .protectedUntil(rules.protectedUntil(m).map(Instant::toString).orElse(null))
                .build();
    }

    private static ScheduleResponse.LineupResponse toLineup(MatchLineup lineup) {
        if (lineup == null) return null;
        return ScheduleResponse.LineupResponse.builder()
                .pokemonNames(lineup.getPokemonNames())
                .pasteUrl(lineup.getPasteUrl())
                .pasteWarnings(lineup.getPasteWarnings())
                .build();
    }

    @Override
    public Class<GetScheduleCommand> commandType() {
        return GetScheduleCommand.class;
    }
}

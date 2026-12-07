package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.BattleGameType;
import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.TeamSheet;
import com.villu.pokefantasy.mediator.Mediator;
import com.villu.pokefantasy.response.LeagueDetailResponse;
import com.villu.pokefantasy.response.LeagueResponse;
import com.villu.pokefantasy.response.LeagueSettingsResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class LeagueFacade {

    private final Mediator mediator;

    public LeagueFacade(Mediator mediator) {
        this.mediator = mediator;
    }

    public String createLeague(String name, String creatorUsername, LeagueFormat format, String expressWeekend)
            throws Exception {
        return mediator.send(new CreateLeagueCommand(name, creatorUsername, format, expressWeekend));
    }

    public void updateFormat(String leagueId, LeagueFormat format, String expressWeekend, String requestingUsername)
            throws Exception {
        mediator.send(new UpdateLeagueFormatCommand(leagueId, format, expressWeekend, requestingUsername));
    }

    public void addMember(String leagueId, String targetUsername, String requestingUsername) throws Exception {
        mediator.send(new AddMemberToLeagueCommand(leagueId, targetUsername, requestingUsername));
    }

    public List<LeagueResponse> getMyLeagues(String username) throws Exception {
        return mediator.send(new GetMyLeaguesCommand(username));
    }

    public LeagueDetailResponse getLeagueDetail(String leagueId, String requestingUsername) throws Exception {
        return mediator.send(new GetLeagueDetailCommand(leagueId, requestingUsername));
    }

    public void removeMember(String leagueId, String targetUsername, String requestingUsername) throws Exception {
        mediator.send(new RemoveMemberFromLeagueCommand(leagueId, targetUsername, requestingUsername));
    }

    public void promoteToAdmin(String leagueId, String targetUsername, String requestingUsername) throws Exception {
        mediator.send(new PromoteMemberToAdminCommand(leagueId, targetUsername, requestingUsername));
    }

    public LeagueSettingsResponse getSettings(String leagueId, String requestingUsername) throws Exception {
        return mediator.send(new GetLeagueSettingsCommand(leagueId, requestingUsername));
    }

    public void updateSettings(String leagueId, Integer coinsPerWin, Integer coinsPerLoss,
                               Integer priceTierS, Integer priceTierA, Integer priceTierB,
                               Integer priceTierC, Integer priceTierD,
                               String seasonStartDate, Integer maxTeamSize,
                               Integer tierPctS, Integer tierPctA, Integer tierPctB,
                               Integer tierPctC, Integer tierPctD,
                               Integer turnTimerSeconds,
                               Integer stealWindowCloseDay, String stealWindowCloseTime,
                               Integer swapWindowCloseDay, String swapWindowCloseTime,
                               BattleGameType battleGameType, Integer pickedTeamSize,
                               TeamSheet teamSheet, Integer bestOf,
                               String requestingUsername) throws Exception {
        mediator.send(new UpdateLeagueSettingsCommand(leagueId, coinsPerWin, coinsPerLoss,
                priceTierS, priceTierA, priceTierB, priceTierC, priceTierD,
                seasonStartDate, maxTeamSize,
                tierPctS, tierPctA, tierPctB, tierPctC, tierPctD,
                turnTimerSeconds,
                stealWindowCloseDay, stealWindowCloseTime,
                swapWindowCloseDay, swapWindowCloseTime,
                battleGameType, pickedTeamSize, teamSheet, bestOf,
                requestingUsername));
    }

    public int getMyCoinBalance(String leagueId, String requestingUsername) throws Exception {
        return mediator.send(new GetMyCoinBalanceCommand(leagueId, requestingUsername));
    }

    public void setMyMvp(String leagueId, String username, String pokemonName) throws Exception {
        mediator.send(new SetLeagueMvpCommand(leagueId, username, pokemonName));
    }
}

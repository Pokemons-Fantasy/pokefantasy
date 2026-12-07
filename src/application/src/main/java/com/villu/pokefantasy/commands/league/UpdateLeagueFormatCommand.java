package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.mediator.Command;

public record UpdateLeagueFormatCommand(String leagueId, LeagueFormat format, String expressWeekend,
                                        String requestingUsername) implements Command {
}

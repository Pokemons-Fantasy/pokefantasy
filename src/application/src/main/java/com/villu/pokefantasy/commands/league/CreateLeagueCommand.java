package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.mediator.Command;

/** {@code format} null = normal; {@code expressWeekend} (sábado ISO) solo cuenta en una liga express. */
public record CreateLeagueCommand(String name, String creatorUsername, LeagueFormat format,
                                  String expressWeekend) implements Command {
}

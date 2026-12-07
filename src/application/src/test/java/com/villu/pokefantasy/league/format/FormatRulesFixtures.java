package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;

/** Resolver de reglas para construir consumidores en tests, con el {@link JornadaWindowService} (real o mock) del test. */
public final class FormatRulesFixtures {

    private FormatRulesFixtures() {}

    public static LeagueFormatRulesResolver standard(JornadaWindowService windows) {
        return new LeagueFormatRulesResolver(new StandardRules(windows));
    }
}

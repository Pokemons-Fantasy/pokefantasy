package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LeagueFormatRulesResolverTest {

    private final StandardRules standard = new StandardRules(new JornadaWindowService());
    private final LeagueFormatRulesResolver resolver = new LeagueFormatRulesResolver(standard);

    @Test
    void sinLiga_reglasNormales() {
        assertThat(resolver.forLeague(null)).isSameAs(standard);
    }

    @Test
    void cualquierLiga_reglasNormales() {
        assertThat(resolver.forLeague(new LeagueEntity())).isSameAs(standard);
    }
}

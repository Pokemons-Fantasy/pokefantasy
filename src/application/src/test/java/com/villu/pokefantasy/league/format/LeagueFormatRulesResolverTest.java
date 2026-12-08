package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.commands.schedule.JornadaWindowService;
import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LeagueFormatRulesResolverTest {

    private final StandardRules standard = new StandardRules(new JornadaWindowService());
    private final Clock clock = Clock.fixed(
            LocalDateTime.of(2026, 12, 12, 10, 0).atZone(LEAGUE_ZONE).toInstant(), LEAGUE_ZONE);
    private final LeagueFormatRulesResolver resolver = new LeagueFormatRulesResolver(standard, clock);

    @Test
    void sinLiga_reglasNormales() {
        assertThat(resolver.forLeague(null)).isSameAs(standard);
    }

    @Test
    void cualquierLiga_reglasNormales() {
        assertThat(resolver.forLeague(new LeagueEntity())).isSameAs(standard);
        LeagueEntity normal = new LeagueEntity();
        normal.setFormat(LeagueFormat.STANDARD);
        assertThat(resolver.forLeague(normal)).isSameAs(standard);
    }

    @Test
    void express_devuelveExpressRules() {
        LeagueEntity league = new LeagueEntity();
        league.setFormat(LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");

        LeagueFormatRules rules = resolver.forLeague(league);

        assertThat(rules).isInstanceOf(ExpressRules.class);
        // El reloj del resolver llega a las reglas: sábado a las 10, el torneo ya ha empezado.
        assertThat(rules.hasSeasonStarted(null, null)).isTrue();
    }

    @Test
    void expressSinFinde_409() {
        LeagueEntity league = new LeagueEntity();
        league.setFormat(LeagueFormat.EXPRESS);
        assertThatThrownBy(() -> resolver.forLeague(league))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La liga express no tiene fin de semana.");
    }
}

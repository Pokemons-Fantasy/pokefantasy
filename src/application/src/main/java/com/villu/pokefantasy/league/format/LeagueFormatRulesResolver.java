package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.repository.entity.LeagueEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

/** Elige las reglas del formato de cada liga (ADR-022): {@link StandardRules} o unas {@link ExpressRules} con su finde. */
@Service
public class LeagueFormatRulesResolver {

    private final StandardRules standard;
    private final Clock clock;

    @Autowired
    public LeagueFormatRulesResolver(StandardRules standard) {
        this(standard, Clock.system(LEAGUE_ZONE));
    }

    /** Para tests: reloj fijo de las reglas express. */
    LeagueFormatRulesResolver(StandardRules standard, Clock clock) {
        this.standard = standard;
        this.clock = clock;
    }

    /** {@code league} puede ser null (calendario sin liga en tests o datos antiguos): formato normal. */
    public LeagueFormatRules forLeague(LeagueEntity league) {
        if (league == null || !league.isExpress()) {
            return standard;
        }
        if (league.getExpressWeekend() == null) {
            throw new IllegalStateException("La liga express no tiene fin de semana.");
        }
        return new ExpressRules(ExpressWeekend.of(league.getExpressWeekend()), clock);
    }
}

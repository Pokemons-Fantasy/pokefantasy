package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.repository.entity.LeagueEntity;
import org.springframework.stereotype.Service;

/** Elige las reglas del formato de cada liga (ADR-022). Hoy solo existe el formato normal. */
@Service
public class LeagueFormatRulesResolver {

    private final StandardRules standard;

    public LeagueFormatRulesResolver(StandardRules standard) {
        this.standard = standard;
    }

    /** {@code league} puede ser null (calendario sin liga en tests o datos antiguos): formato normal. */
    public LeagueFormatRules forLeague(LeagueEntity league) {
        return standard;
    }
}

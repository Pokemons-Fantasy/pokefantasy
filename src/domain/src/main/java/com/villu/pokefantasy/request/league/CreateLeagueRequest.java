package com.villu.pokefantasy.request.league;

import com.villu.pokefantasy.dto.LeagueFormat;
import lombok.Data;

@Data
public class CreateLeagueRequest {
    private String name;
    /** Opcional: sin él la liga es normal. */
    private LeagueFormat format;
    /** Sábado (yyyy-MM-dd) del fin de semana del torneo; solo en una liga express. */
    private String expressWeekend;
}

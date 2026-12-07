package com.villu.pokefantasy.request.league;

import com.villu.pokefantasy.dto.LeagueFormat;
import lombok.Data;

@Data
public class UpdateLeagueFormatRequest {
    private LeagueFormat format;
    /** Sábado (yyyy-MM-dd) del fin de semana del torneo; solo en una liga express. */
    private String expressWeekend;
}

package com.villu.pokefantasy.response;

import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.LeagueStatus;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class LeagueDetailResponse {
    private String id;
    private String name;
    private String createdBy;
    private List<LeagueMemberResponse> members;
    /** Obsoleto: ningún comando lo pasa de SETUP a ACTIVE. La fase de la liga sale de draftStatus. */
    private LeagueStatus status;
    /** Estado del draft vigente (activo o, si no hay, el último); null si la liga no tiene draft. */
    private DraftStatus draftStatus;
    /** Formato de la liga (las ligas antiguas, sin formato guardado, son STANDARD). */
    private LeagueFormat format;
    /** Sábado (yyyy-MM-dd) del torneo de una liga express; null en una liga normal. */
    private String expressWeekend;
}

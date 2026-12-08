package com.villu.pokefantasy.repository.entity;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.dto.LeagueStatus;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;

@Data
@Document(collection = "leagues")
// "Mis ligas" (findByMemberUsername) filtra por members.username.
@CompoundIndex(name = "members_username", def = "{'members.username': 1}")
// El import rápido de las ligas express (findExpressInPlay, cada 3 min) filtra por formato y sábado.
@CompoundIndex(name = "format_expressWeekend", def = "{'format': 1, 'expressWeekend': 1}")
public class LeagueEntity {
    @Id
    private String id;
    @Version
    private Long version;
    private String name;
    private String createdBy;
    private List<LeagueMember> members = new ArrayList<>();
    private LeagueStatus status;
    private LeagueSettings settings;
    /**
     * Fuera de {@link LeagueSettings}: guardar los ajustes los reconstruye enteros y un front viejo convertiría la
     * liga en normal. {@code null} = {@link LeagueFormat#STANDARD} (ligas anteriores, sin migración).
     */
    private LeagueFormat format;
    /** Liga express: sábado del fin de semana del torneo (ISO "YYYY-MM-DD"); {@code null} en las normales. */
    private String expressWeekend;

    /** No es un getter de propiedad: no se persiste. */
    public boolean isExpress() {
        return format == LeagueFormat.EXPRESS;
    }

    /** Tope de equipo si la liga no tiene {@code maxTeamSize} (ligas anteriores al ajuste). */
    public static final int DEFAULT_MAX_TEAM_SIZE = 10;

    /**
     * Tope de Pokémon por equipo: rondas del draft y límite de compras y robos. {@code maxTeamSize} de los ajustes,
     * o {@link #DEFAULT_MAX_TEAM_SIZE}. No es un getter de propiedad: no se persiste.
     */
    public int maxTeamSize() {
        Integer max = settings == null ? null : settings.getMaxTeamSize();
        return max != null && max > 0 ? max : DEFAULT_MAX_TEAM_SIZE;
    }
}

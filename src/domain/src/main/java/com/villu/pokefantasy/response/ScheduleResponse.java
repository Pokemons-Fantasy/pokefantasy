package com.villu.pokefantasy.response;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.MatchStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScheduleResponse {

    private String leagueId;
    private List<JornadaResponse> jornadas;
    /** Estado de las ventanas calculado por el backend (única fuente de verdad). */
    private boolean stealWindowOpen;
    private boolean swapWindowOpen;
    /** La jornada 1 tiene algún resultado o ya cerró su mercado: la fecha de inicio ya no se cambia. */
    private Boolean seasonStarted;
    /** Formato de la liga (STANDARD si no tiene uno guardado). */
    private LeagueFormat format;
    /** Sábado (yyyy-MM-dd) del torneo de una liga express; null en una liga normal. */
    private String expressWeekend;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JornadaResponse {
        private int roundNumber;
        private List<MatchResponse> matches;
        private String startDate;      // "YYYY-MM-DD", null if not configured
        private String stealDeadline;  // "YYYY-MM-DDTHH:mm:ss", null if no startDate
        private String swapDeadline;   // "YYYY-MM-DDTHH:mm:ss", null if no startDate
        /** Desde cuándo se puede declarar la alineación (cierre del mercado); {@code null} sin fecha. */
        private String lineupOpensAt;
        /** El admin puede mover esta jornada y las siguientes ({@code POST /schedule/shift}). */
        private Boolean shiftable;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MatchResponse {
        private String id;
        private String player1;
        private String player2;
        private String winnerUsername;
        private MatchStatus status;
        /** Marcador desde el punto de vista del ganador; {@code null} si no se indicó. */
        private Integer winnerScore;
        private Integer loserScore;
        /** Si cada jugador ha enviado ya su alineación (lo ve todo el mundo). */
        private boolean player1LineupSubmitted;
        private boolean player2LineupSubmitted;
        /** La alineación de cada lado: solo la propia hasta que estén las dos; después, todo el mundo. */
        private LineupResponse player1Lineup;
        private LineupResponse player2Lineup;
        /** Quien pide puede declarar (o cambiar) su alineación ahora mismo. */
        private boolean lineupOpen;
        /** Quien pide podrá declarar su alineación cuando cierre el mercado ({@code lineupOpensAt} de la jornada). */
        private boolean lineupPending;
        /** Replays de Showdown con los que se importó el resultado, en orden de partida. */
        private List<String> replayIds;
        /** Avisos del import (lo que se llevó fuera de la alineación). */
        private List<String> importWarnings;
        /** Liga express: hasta cuándo (instante ISO) están protegidos los Pokémon de las dos alineaciones reveladas; null si no lo están. */
        private String protectedUntil;
        /**
         * Por qué quien pide no puede declarar ahora aunque el periodo esté abierto (p. ej. en express, revelar antes
         * del sábado); null si puede o si no le toca.
         */
        private String lineupBlockedReason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LineupResponse {
        private List<String> pokemonNames;
        /** Enlace al equipo completo (lista abierta). */
        private String pasteUrl;
        /** Diferencias entre el paste y la alineación. */
        private List<String> pasteWarnings;
    }
}

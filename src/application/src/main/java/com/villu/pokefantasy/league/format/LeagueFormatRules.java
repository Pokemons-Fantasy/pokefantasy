package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.dto.LeagueSettings;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Dueño de las reglas que cambian según el formato de la liga: calendario, cuándo está abierto el mercado,
 * bloqueos de lo que entra en un equipo, cuándo se declara la alineación, qué replays cuentan, aplazar y si la
 * temporada ha empezado. Cada formato es una implementación; {@link LeagueFormatRulesResolver} elige la de cada
 * liga (ADR-022). {@code settings} puede ser null en ligas antiguas: valores por defecto.
 */
public interface LeagueFormatRules {

    /** Calendario que se genera al completar el draft. */
    List<Jornada> generateSchedule(List<String> players, LeagueSettings settings);

    boolean isMarketOpen(ScheduleEntity schedule, LeagueSettings settings, MarketWindow window);

    /** Cierre de {@code window} en {@code jornada}; vacío si la jornada no tiene fecha. */
    Optional<LocalDateTime> marketDeadline(Jornada jornada, LeagueSettings settings, MarketWindow window);

    /** Bloquea lo que entra ahora en un equipo (robo, trade, swap, compra); 409 si ya no se puede. */
    void lockOnEntry(DraftPick pick, ScheduleEntity schedule);

    boolean isLocked(DraftPick pick, ScheduleEntity schedule);

    /** Mensaje del 409 de un Pokémon bloqueado. */
    String lockedMessage(DraftPick pick, ScheduleEntity schedule);

    /** Por qué {@code username} no puede declarar ahora su alineación en {@code match}; vacío si puede. */
    Optional<String> lineupBlockedReason(ScheduleEntity schedule, Jornada jornada, Match match,
                                         LeagueSettings settings, String username);

    /** 409 con el motivo de {@link #lineupBlockedReason} si {@code username} no puede declarar ahora. */
    default void requireLineupOpen(ScheduleEntity schedule, Jornada jornada, Match match, LeagueSettings settings,
                                   String username) {
        lineupBlockedReason(schedule, jornada, match, settings, username).ifPresent(reason -> {
            throw new IllegalStateException(reason);
        });
    }

    boolean isLineupOpen(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings);

    /** La alineación de {@code jornada} aún no se puede declarar, pero se podrá. */
    boolean isLineupPending(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings);

    Optional<LocalDateTime> lineupOpensAt(Jornada jornada, LeagueSettings settings);

    /** Partidos pendientes que el import automático puede intentar (sin mirar la vinculación a Showdown). */
    List<Match> autoImportCandidates(ScheduleEntity schedule, LeagueSettings settings);

    ReplayWindow replayWindow(Jornada jornada, Match match, LeagueSettings settings);

    /** Hasta cuándo protege la alineación revelada de {@code match} a sus Pokémon; vacío si no protege. */
    Optional<Instant> protectedUntil(Match match);

    boolean isShiftable(ScheduleEntity schedule, Jornada jornada);

    boolean hasSeasonStarted(ScheduleEntity schedule, LeagueSettings settings);
}

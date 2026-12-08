package com.villu.pokefantasy.league.format;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;

/**
 * Fin de semana de una liga express, en hora de la liga ({@code LEAGUE_ZONE}): se juega de sábado 00:00 a domingo
 * 23:59 y valen los replays subidos hasta el lunes 23:59. Los finales son exclusivos.
 */
public record ExpressWeekend(LocalDate saturday) {

    private static final String INVALID = "Elige el sábado del fin de semana del torneo.";

    public static ExpressWeekend of(String isoSaturday) {
        return new ExpressWeekend(LocalDate.parse(isoSaturday));
    }

    /** El sábado de un torneo que aún no ha terminado (su domingo es hoy o después); 400 si no. */
    public static ExpressWeekend requireValid(String isoSaturday, LocalDate today) {
        LocalDate saturday;
        try {
            saturday = isoSaturday == null ? null : LocalDate.parse(isoSaturday);
        } catch (DateTimeParseException e) {
            saturday = null;
        }
        if (saturday == null || saturday.getDayOfWeek() != DayOfWeek.SATURDAY) {
            throw new IllegalArgumentException(INVALID);
        }
        if (saturday.plusDays(1).isBefore(today)) {
            throw new IllegalArgumentException("Ese fin de semana ya ha pasado.");
        }
        return new ExpressWeekend(saturday);
    }

    /** Sábado 00:00. */
    public LocalDateTime start() {
        return saturday.atStartOfDay();
    }

    /** Lunes 00:00 (exclusivo): fin del torneo y del mercado. */
    public LocalDateTime end() {
        return saturday.plusDays(2).atStartOfDay();
    }

    /** Domingo 23:59: el cierre que se enseña. */
    public LocalDateTime lastMinute() {
        return saturday.plusDays(1).atTime(LocalTime.of(23, 59));
    }

    /** Martes 00:00 (exclusivo): fin de los replays válidos. */
    public LocalDateTime replaysUntil() {
        return saturday.plusDays(3).atStartOfDay();
    }

    public boolean isPlaying(LocalDateTime now) {
        return !now.isBefore(start()) && now.isBefore(end());
    }
}

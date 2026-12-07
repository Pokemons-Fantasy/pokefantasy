package com.villu.pokefantasy.league.format;

import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExpressWeekendTest {

    @Test
    void fechas_delTorneo() {
        ExpressWeekend w = ExpressWeekend.of("2026-12-12");
        assertThat(w.start()).isEqualTo(LocalDateTime.of(2026, 12, 12, 0, 0));
        assertThat(w.end()).isEqualTo(LocalDateTime.of(2026, 12, 14, 0, 0));
        assertThat(w.lastMinute()).isEqualTo(LocalDateTime.of(2026, 12, 13, 23, 59));
        assertThat(w.replaysUntil()).isEqualTo(LocalDateTime.of(2026, 12, 15, 0, 0));
    }

    @Test
    void isPlaying_bordes() {
        ExpressWeekend w = ExpressWeekend.of("2026-12-12");
        assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 11, 23, 59))).isFalse();
        assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 12, 0, 0))).isTrue();
        assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 13, 23, 59, 59))).isTrue();
        assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 14, 0, 0))).isFalse();
    }

    @Test
    void requireValid_noSabado_400() {
        assertThatThrownBy(() -> ExpressWeekend.requireValid("2026-12-11", LocalDate.of(2026, 12, 7)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Elige el sábado del fin de semana del torneo.");
        assertThatThrownBy(() -> ExpressWeekend.requireValid(null, LocalDate.of(2026, 12, 7)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Elige el sábado del fin de semana del torneo.");
        assertThatThrownBy(() -> ExpressWeekend.requireValid("sábado", LocalDate.of(2026, 12, 7)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Elige el sábado del fin de semana del torneo.");
    }

    @Test
    void requireValid_pasado_400_yElDomingoEnCursoVale() {
        assertThatThrownBy(() -> ExpressWeekend.requireValid("2026-12-05", LocalDate.of(2026, 12, 7)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Ese fin de semana ya ha pasado.");
        assertThat(ExpressWeekend.requireValid("2026-12-05", LocalDate.of(2026, 12, 6)).saturday())
                .isEqualTo(LocalDate.of(2026, 12, 5));
    }

    @Test
    void revealedAt_elMasTardio() {
        Match match = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        match.setPlayer1Lineup(lineup("2026-12-12T09:05:00Z"));
        assertThat(match.revealedAt()).isNull();

        match.setPlayer2Lineup(lineup("2026-12-12T09:00:00Z"));
        assertThat(match.revealedAt()).isEqualTo(Instant.parse("2026-12-12T09:05:00Z"));
    }

    private static MatchLineup lineup(String submittedAt) {
        return new MatchLineup(List.of("Pikachu"), null, List.of(), Instant.parse(submittedAt));
    }
}

package com.villu.pokefantasy.commands.schedule;

import java.time.Clock;
import java.time.LocalDateTime;

/** {@link JornadaWindowService} con el reloj parado en una hora de pared española, para tests de otros paquetes. */
public final class WindowClock {

    private WindowClock() {}

    public static JornadaWindowService at(LocalDateTime madridNow) {
        return new JornadaWindowService(Clock.fixed(
                madridNow.atZone(JornadaWindowService.LEAGUE_ZONE).toInstant(), JornadaWindowService.LEAGUE_ZONE));
    }
}

package com.villu.pokefantasy.team;

import com.villu.pokefantasy.league.format.MarketWindow;

/**
 * Operaciones que cambian equipos después del draft. Cada una se hace en una ventana de la jornada
 * (robos o intercambios) y tiene sus mensajes para cuando el draft no ha acabado o la ventana está cerrada.
 */
public enum TeamOperation {

    STEAL(MarketWindow.STEAL,
            "Los robos solo se pueden hacer con el draft completado",
            "La ventana de robos no está abierta."),
    TRADE(MarketWindow.SWAP,
            "Los intercambios solo se pueden hacer con el draft completado",
            "La ventana de intercambios no está abierta."),
    SWAP(MarketWindow.SWAP,
            "Los intercambios con el banquillo solo se pueden hacer con el draft completado",
            "El intercambio con el banquillo no está permitido en este momento. "
                    + "El plazo cerró o los resultados de la jornada anterior aún no están completos."),
    BUY(MarketWindow.SWAP,
            "Las compras del banquillo solo se pueden hacer con el draft completado",
            "La compra de Pokémon del banquillo no está permitida en este momento. "
                    + "El plazo cerró o los resultados de la jornada anterior aún no están completos."),
    RELEASE(MarketWindow.SWAP,
            "Solo se pueden liberar Pokémon una vez completado el draft",
            "La ventana de intercambios está cerrada. Solo puedes liberar Pokémon con ella abierta.");

    final MarketWindow window;
    final String draftNotCompletedMessage;
    final String windowClosedMessage;

    TeamOperation(MarketWindow window, String draftNotCompletedMessage, String windowClosedMessage) {
        this.window = window;
        this.draftNotCompletedMessage = draftNotCompletedMessage;
        this.windowClosedMessage = windowClosedMessage;
    }
}

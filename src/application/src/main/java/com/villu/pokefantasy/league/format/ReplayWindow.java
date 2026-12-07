package com.villu.pokefantasy.league.format;

/**
 * Qué replays de Showdown pueden contar para un partido (epoch en segundos).
 *
 * @param fromEpoch         subidos desde aquí; null = sin cota (jornada sin fecha)
 * @param untilEpoch        y antes de aquí (exclusivo); null = sin cota
 * @param marketClosedEpoch en Bo1 cuenta la primera partida subida desde aquí (cierre del mercado en el formato
 *                          normal, revelado de las alineaciones en express); null = sin cota
 */
public record ReplayWindow(Long fromEpoch, Long untilEpoch, Long marketClosedEpoch) {}

package com.villu.pokefantasy.league.format;

/**
 * Qué replays de Showdown pueden contar para un partido (epoch en segundos).
 *
 * @param fromEpoch         subidos desde aquí; null = sin cota (jornada sin fecha)
 * @param marketClosedEpoch cierre del mercado: en Bo1 cuenta la primera partida subida desde aquí; null = sin cierre
 */
public record ReplayWindow(Long fromEpoch, Long marketClosedEpoch) {}

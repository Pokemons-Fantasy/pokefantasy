package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.mediator.Command;

/**
 * Consulta: partidos que el import automático debe mirar, de las ligas de un formato (cada uno tiene su job):
 * los candidatos los decide {@code LeagueFormatRules.autoImportCandidates} y solo cuentan si los dos tienen Showdown
 * vinculado.
 */
public record ListAutoImportTargetsCommand(LeagueFormat format) implements Command {}

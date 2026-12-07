# Liga express, PR 1: política por formato (`StandardRules`) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Sacar a una interfaz `LeagueFormatRules` todo lo que hoy decide el mercado, los bloqueos, la alineación, el import de replays y el calendario según la jornada activa, con una única implementación `StandardRules` que reproduce **exactamente** el comportamiento actual.

**Architecture:** Paquete nuevo `com.villu.pokefantasy.league.format` en `application`. `StandardRules` delega en `JornadaWindowService` (que se queda como calculadora de ventanas del formato normal) y en `RoundRobinScheduler`, y se queda con la lógica de bloqueo que hoy vive en `TeamTransferService`. Los consumidores obtienen las reglas con `LeagueFormatRulesResolver.forLeague(league)`, que en este PR siempre devuelve `StandardRules`; el PR 2 añadirá `ExpressRules` y leerá `league.getFormat()`.

**Tech Stack:** Java 21, Spring Boot (parent de `src/pom.xml`), JUnit 5, Mockito, AssertJ, Maven wrapper.

**Spec:** `C:\PokeFantasy\vault\50 Features\Liga express.md` (sección "Diseño técnico" y "Entrega", punto 1).

## Global Constraints

- **Cero cambios de comportamiento.** Mismos mensajes, mismos códigos HTTP, mismo orden de validaciones, mismas respuestas. Ningún DTO ni endpoint cambia: el front no se entera.
- `StandardRules` llama a **los mismos métodos** de `JornadaWindowService` que llaman hoy los consumidores (`isStealWindowOpen(schedule, settings)`, `isSwapWindowOpen(schedule, settings)`, `getActiveJornada`, `isJornadaCompleted`, `isLineupPeriodOpen`, `isLineupPeriodPending`, `lineupOpensAt`, `isShiftable`, `hasSeasonStarted`, `getStealDeadline`, `getSwapDeadline`): los tests de handlers mockean `JornadaWindowService` y sus stubs tienen que seguir valiendo.
- Los tests existentes solo cambian en **cómo se construye** el objeto bajo prueba, salvo los de bloqueo de `TeamTransferServiceTest`, que se **mueven** a `StandardRulesTest` (Task 2). Ninguna aserción se relaja.
- Fuera de este PR (se quedan como están, son del formato normal): `ShiftScheduleCommandHandler`, `WindowReminderService`, `ListDueWindowRemindersCommandHandler`, `JornadaCompletionNotifier`, `ReplayCandidates` (su cota `fromEpoch + WEEK_SECONDS`). El PR 2 decide qué hacen en express.
- Sin migraciones, sin campos nuevos en entidades.
- Rama `feature/liga-express-reglas` desde `develop`; PR a `develop`. Antes de push: `./mvnw -B -ntp -f src/pom.xml clean verify` con Docker abierto (gate JaCoCo 80 %).
- Commits con `git commit -F <archivo>` (UTF-8 sin BOM), terminados en `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Test de una clase: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest=<Clase> -Dsurefire.failIfNoSpecifiedTests=false`.

## Review Focus

1. **Orden de mensajes en `DeclareLineupCommandHandler`**: partido no pendiente o de otra jornada → "Solo se puede declarar la alineación de un partido pendiente de la jornada actual."; jornada sin fecha → "La alineación se declara con las fechas de la temporada configuradas."; mercado sin cerrar → "La alineación se puede declarar desde el cierre del mercado (dd/MM HH:mm)." — en ese orden. Lo cubren los tests actuales de `DeclareLineupCommandHandlerTest`, que no se tocan.
2. **`GetDraftStatus` con draft completado y liga inexistente**: sigue devolviendo `locked` calculado (resolver con `null` → `StandardRules`). Test en Task 2.
3. **Trade aceptado en la última jornada**: las dos transferencias de `RespondToTradeCommandHandler` bloquean hasta la misma jornada. Test en Task 2.
4. **`ProposeTrade` sin calendario**: nada bloqueado, no lanza. Lo cubre el test actual de `ProposeTradeCommandHandlerTest`.
5. **Import automático de una liga con jornada sin fecha**: no sale como candidato. Test en Task 1 (`autoImportCandidates_jornadaSinFecha_vacio`).

---

## File Structure

`application/src/main/java/com/villu/pokefantasy/league/format/`
- `MarketWindow.java` — enum `STEAL`, `SWAP` (sustituye a `TeamOperation.Window`).
- `ReplayWindow.java` — `record ReplayWindow(Long fromEpoch, Long marketClosedEpoch)`.
- `LeagueFormatRules.java` — la interfaz.
- `StandardRules.java` — `@Service`, implementación del formato normal.
- `LeagueFormatRulesResolver.java` — `@Service`, elige las reglas de una liga.

`application/src/test/java/com/villu/pokefantasy/league/format/`
- `StandardRulesTest.java`, `LeagueFormatRulesResolverTest.java`
- `FormatRulesFixtures.java` — `static LeagueFormatRulesResolver standard(JornadaWindowService windows)` para construir consumidores en tests.

Modificados: `team/TeamTransferService.java`, `team/TeamOperation.java`, handlers de `commands/steal`, `commands/trade` (propose, respond), `commands/bench` (buy, swap, release), `commands/draft/GetDraftStatusCommandHandler.java`, `commands/draft/DraftCompletionService.java`, `commands/schedule/{GetScheduleCommandHandler, DeclareLineupCommandHandler, ListAutoImportTargetsCommandHandler, ReplayImportService}.java`, `commands/league/UpdateLeagueSettingsCommandHandler.java`, y sus tests (solo construcción). Docs: `CLAUDE.md` del repo; en el vault, ADR-022 y la nota de la feature.

---

### Task 1: Paquete `league.format` con `StandardRules`

**Files:**
- Create: los 5 de `league/format/` de arriba, `StandardRulesTest.java`, `LeagueFormatRulesResolverTest.java`, `FormatRulesFixtures.java`

**Interfaces:**
- Produces:

```java
public enum MarketWindow { STEAL, SWAP }

public record ReplayWindow(Long fromEpoch, Long marketClosedEpoch) {}

public interface LeagueFormatRules {
    /** Calendario al completar el draft. */
    List<Jornada> generateSchedule(List<String> players, LeagueSettings settings);

    boolean isMarketOpen(ScheduleEntity schedule, LeagueSettings settings, MarketWindow window);
    /** Cierre de {@code window} en {@code jornada}; vacío si la jornada no tiene fecha. */
    Optional<LocalDateTime> marketDeadline(Jornada jornada, LeagueSettings settings, MarketWindow window);

    /** Bloquea lo que entra ahora en un equipo; 409 ("La temporada ha terminado") si ya no se puede. */
    void lockOnEntry(DraftPick pick, ScheduleEntity schedule);
    boolean isLocked(DraftPick pick, ScheduleEntity schedule);
    String lockedMessage(DraftPick pick);

    /** 409 con el mensaje que toque si {@code match} no admite alineación ahora. */
    void requireLineupOpen(ScheduleEntity schedule, Jornada jornada, Match match, LeagueSettings settings);
    boolean isLineupOpen(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings);
    boolean isLineupPending(ScheduleEntity schedule, Jornada jornada, LeagueSettings settings);
    Optional<LocalDateTime> lineupOpensAt(Jornada jornada, LeagueSettings settings);

    /** Partidos pendientes que el import automático puede intentar (sin mirar vinculación a Showdown). */
    List<Match> autoImportCandidates(ScheduleEntity schedule, LeagueSettings settings);
    ReplayWindow replayWindow(Jornada jornada, Match match, LeagueSettings settings);

    boolean isShiftable(ScheduleEntity schedule, Jornada jornada);
    boolean hasSeasonStarted(ScheduleEntity schedule, LeagueSettings settings);
}

@Service public class LeagueFormatRulesResolver {
    public LeagueFormatRulesResolver(StandardRules standard);
    /** {@code league} puede ser null. En este PR siempre {@code StandardRules}. */
    public LeagueFormatRules forLeague(LeagueEntity league);
}

// test
public final class FormatRulesFixtures {
    public static LeagueFormatRulesResolver standard(JornadaWindowService windows);
}
```

Notas de implementación de `StandardRules(JornadaWindowService windows)`:
- `generateSchedule`: `RoundRobinScheduler.generate(players, seasonStart)` con `seasonStart` = `settings.getSeasonStartDate()` parseado, o `null` si `settings` o la fecha son null (lo que hoy hace `DraftCompletionService.seasonStart`).
- `lockOnEntry`: jornada activa (`windows.getActiveJornada`) → `pick.setLockedThroughJornada(n)` y `pick.setLockedUntil(null)`; sin jornada activa, `IllegalStateException("La temporada ha terminado")`.
- `isLocked` / `lockedMessage`: lo de hoy en `TeamTransferService.isLocked` / `requireUnlocked` (`"'" + nombre + "' está bloqueado hasta que termine la jornada " + n + "."`).
- `requireLineupOpen`: las tres comprobaciones de `DeclareLineupCommandHandler` líneas 87-101, con sus mensajes y `OPENS_AT` (`DateTimeFormatter` que hoy está en el handler: se mueve aquí).
- `autoImportCandidates`: jornada activa; si no hay o `!windows.isLineupPeriodOpen(...)` → lista vacía; si no, sus partidos no `COMPLETED`.
- `replayWindow`: `fromEpoch` y `marketClosedEpoch` como en `ReplayImportService` líneas 67-71 (ignora `match`).

- [ ] **Step 1: Write the failing tests**

`StandardRulesTest` (con `new JornadaWindowService(Clock.fixed(...))` real, como `JornadaWindowServiceTest`, y `LockFixtures.scheduleWithActiveJornada`):

```java
@Test void generateSchedule_conFecha_jornadasSemanales() {
    var s = rules().generateSchedule(List.of("a", "b", "c", "d"), settingsWithStart("2026-06-06"));
    assertThat(s).hasSize(6);
    assertThat(s.get(0).getStartDate()).isEqualTo("2026-06-06");
    assertThat(s.get(1).getStartDate()).isEqualTo("2026-06-13");
}
@Test void generateSchedule_sinAjustes_sinFechas() {
    assertThat(rules().generateSchedule(List.of("a", "b"), null)).allMatch(j -> j.getStartDate() == null);
}
@Test void isMarketOpen_steal_usaVentanaDeRobos() // mock JornadaWindowService: STEAL → isStealWindowOpen(schedule, settings); verify; SWAP → isSwapWindowOpen
@Test void lockOnEntry_bloqueaHastaLaJornadaActiva() {
    var pick = pick(); pick.setLockedUntil(Instant.now());
    rules().lockOnEntry(pick, scheduleWithActiveJornada("l", 3));
    assertThat(pick.getLockedThroughJornada()).isEqualTo(3);
    assertThat(pick.getLockedUntil()).isNull();
}
@Test void lockOnEntry_temporadaTerminada_409() {
    assertThatThrownBy(() -> rules().lockOnEntry(pick(), allCompleted()))
        .isInstanceOf(IllegalStateException.class).hasMessage("La temporada ha terminado");
}
@Test void lockedMessage() {
    assertThat(rules().lockedMessage(lockedThrough("Pikachu", 2)))
        .isEqualTo("'Pikachu' está bloqueado hasta que termine la jornada 2.");
}
@Test void autoImportCandidates_mercadoCerrado_pendientesDeLaActiva()   // jornada 2 activa con fecha y reloj tras el cierre: solo sus PENDING
@Test void autoImportCandidates_mercadoAbierto_vacio()
@Test void autoImportCandidates_jornadaSinFecha_vacio()
@Test void replayWindow_lunesDeLaSemanaYCierreDelMercado() {
    // jornada con startDate "2026-06-06" (sábado), ajustes por defecto
    var w = rules().replayWindow(jornada("2026-06-06"), match, null);
    assertThat(w.fromEpoch()).isEqualTo(LocalDate.of(2026, 6, 1).atStartOfDay(LEAGUE_ZONE).toEpochSecond());
    assertThat(w.marketClosedEpoch()).isEqualTo(LocalDateTime.of(2026, 6, 5, 16, 0).atZone(LEAGUE_ZONE).toEpochSecond());
}
@Test void replayWindow_sinFecha_nulls()
```

Los tests de bloqueo que hoy están en `TeamTransferServiceTest` (`isLocked_jornadaPendiente_true`, `isLocked_jornadaCompletada_false`, `isLocked_resultadoDeshecho_vuelveABloquear`, `isLocked_sinJornada_false`, `isLocked_jornadaInexistente_false`) se **copian** aquí contra `StandardRules.isLocked`, con las mismas aserciones; en Task 2 se borran de allí.

`requireLineupOpen`: un test por mensaje, mismos textos que el Review Focus 1, más el caso que pasa.

`LeagueFormatRulesResolverTest`: `forLeague(null)` y `forLeague(new LeagueEntity())` devuelven la instancia de `StandardRules` inyectada (`isSameAs`).

- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest='StandardRulesTest,LeagueFormatRulesResolverTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: error de compilación (no existen las clases).

- [ ] **Step 3: Implement** los 5 ficheros de `league/format/` y `FormatRulesFixtures` según la sección Interfaces. Javadoc de la interfaz en español explicando que es el dueño de las reglas que dependen del formato de liga.

- [ ] **Step 4: Run to verify they pass** — mismo comando. Expected: `BUILD SUCCESS`, todos en verde.

- [ ] **Step 5: Commit** — `feat(format): LeagueFormatRules con StandardRules (sin consumidores aún)`

---

### Task 2: Mercado y bloqueos pasan por las reglas

**Files:**
- Modify: `team/TeamTransferService.java`, `team/TeamOperation.java`, `commands/steal/StealPokemonCommandHandler.java`, `commands/trade/RespondToTradeCommandHandler.java`, `commands/trade/ProposeTradeCommandHandler.java`, `commands/bench/{BuyFromBench,SwapWithBench,ReleasePokemon}CommandHandler.java`, `commands/draft/GetDraftStatusCommandHandler.java`
- Test: `team/TeamTransferServiceTest.java` y los tests de esos handlers (construcción)

**Interfaces:**
- Consumes: `LeagueFormatRulesResolver.forLeague`, `LeagueFormatRules.{isMarketOpen, lockOnEntry, isLocked, lockedMessage}`, `MarketWindow`, `FormatRulesFixtures.standard`.
- Produces (API nueva de `TeamTransferService`; desaparecen `currentJornada` y los parámetros `int jornada`):

```java
public TeamTransferService(DraftRepository, ScheduleRepository, LeagueRepository, LeagueFormatRulesResolver rulesResolver);
public record Market(DraftEntity draft, LeagueEntity league, ScheduleEntity schedule, LeagueFormatRules rules) {}
public Market openMarket(String leagueId, TeamOperation operation);              // usa rules.isMarketOpen(schedule, settings, operation.window)
public boolean isLocked(DraftPick pick, LeagueEntity league, ScheduleEntity schedule);   // schedule null → false
public void requireUnlocked(DraftPick pick, LeagueEntity league, ScheduleEntity schedule); // 409 con rules.lockedMessage
public void transfer(Market market, DraftPick pick, String newOwner, Instant now);
public DraftPick addFromBench(Market market, String username, ClosedListEntity entry, Instant now);
public void replaceWithBench(Market market, DraftPick given, ClosedListEntity entry);
```

`TeamOperation.window` pasa a ser de tipo `MarketWindow` (se borra el enum interno `Window`). En `GetDraftStatusCommandHandler`, con el draft `COMPLETED` se lee además la liga (`leagueRepository.findById(...).orElse(null)`) para `isLocked`.

- [ ] **Step 1: Adapt the tests**
  - En cada test de handler y en `TeamTransferServiceTest`, `new TeamTransferService(..., jornadaWindowService)` → `new TeamTransferService(..., FormatRulesFixtures.standard(jornadaWindowService))`. Los stubs de `jornadaWindowService` no cambian.
  - `TeamTransferServiceTest`: borrar los `isLocked_*`, `requireUnlocked_bloqueado_mensaje` y `currentJornada` (ya cubiertos en `StandardRulesTest`) y añadir:

```java
@Test void requireUnlocked_delegaEnLasReglas() {
    var schedule = schedule(jornada(1, MatchStatus.COMPLETED), jornada(2, MatchStatus.PENDING));
    assertThatThrownBy(() -> withRealWindows().requireUnlocked(lockedThrough(2), league(), schedule))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("'Pikachu' está bloqueado hasta que termine la jornada 2.");
    assertThatCode(() -> withRealWindows().requireUnlocked(lockedThrough(1), league(), schedule)).doesNotThrowAnyException();
}
@Test void transfer_bloqueaHastaLaJornadaActiva()   // market con jornada 3 activa → pick.getLockedThroughJornada()==3, dueño nuevo, pickedAt=now
@Test void isLocked_sinCalendario_false()            // schedule null
```
  - `RespondToTradeCommandHandlerTest`: test nuevo `aceptar_bloqueaLosDosHastaLaMismaJornada` (Review Focus 3): los dos picks quedan con `lockedThroughJornada` = jornada activa.
  - `GetDraftStatusCommandHandlerTest`: test nuevo `completado_sinLiga_calculaLocked` (Review Focus 2): `leagueRepository.findById` vacío, pick con `lockedThroughJornada` de la jornada activa → `locked == true`.

- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dsurefire.failIfNoSpecifiedTests=false -Dtest='TeamTransferServiceTest,*Steal*Test,*Trade*Test,*Bench*Test,ReleasePokemonCommandHandlerTest,GetDraftStatusCommandHandlerTest'`
Expected: errores de compilación por las firmas nuevas.

- [ ] **Step 3: Implement** la API de arriba y actualizar las llamadas de los 7 handlers (`requireUnlocked(pick, market.league(), market.schedule())`, `transfer(market, pick, ...)`, etc.). `ProposeTradeCommandHandler` pasa `league` y el `schedule` que ya lee (puede ser null).

- [ ] **Step 4: Run to verify they pass** — mismo comando. Expected: `BUILD SUCCESS`.

- [ ] **Step 5: Commit** — `refactor(mercado): ventanas y bloqueos a través de LeagueFormatRules`

---

### Task 3: Calendario, alineación, import y ajustes pasan por las reglas

**Files:**
- Modify: `commands/draft/DraftCompletionService.java`, `commands/schedule/GetScheduleCommandHandler.java`, `commands/schedule/DeclareLineupCommandHandler.java`, `commands/schedule/ListAutoImportTargetsCommandHandler.java`, `commands/schedule/ReplayImportService.java`, `commands/league/UpdateLeagueSettingsCommandHandler.java`
- Test: sus tests (`DraftCompletionService*`, `GetScheduleCommandHandlerTest`, `DeclareLineupCommandHandlerTest`, `ListAutoImportTargetsCommandHandlerTest`, `ImportSeriesCommandHandlerTest`, `PrepareReplayImportCommandHandlerTest`, `UpdateLeagueSettings*Test`) solo en construcción

**Interfaces:**
- Consumes: `LeagueFormatRulesResolver.forLeague` y los métodos de calendario, alineación, import y temporada de `LeagueFormatRules`.
- Produces: los seis inyectan `LeagueFormatRulesResolver` en lugar de `JornadaWindowService` (y `DraftCompletionService` deja de importar `RoundRobinScheduler`).

Correspondencia (un cambio por llamada, nada más):

| Hoy | Pasa a |
|---|---|
| `DraftCompletionService`: `RoundRobinScheduler.generate(turnOrder, seasonStart(league))` | `rules.generateSchedule(turnOrder, league.getSettings())` (borrar `seasonStart`) |
| `GetSchedule`: `getStealDeadline` / `getSwapDeadline` | `rules.marketDeadline(j, settings, STEAL/SWAP).map(toString).orElse(null)` |
| `GetSchedule`: `isLineupPeriodOpen/Pending`, `lineupOpensAt`, `isShiftable`, `isSteal/SwapWindowOpen`, `hasSeasonStarted` | el método homónimo de `rules` (`isMarketOpen(..., STEAL/SWAP)` para las ventanas) |
| `DeclareLineup` líneas 87-101 | `rules.requireLineupOpen(schedule, jornada, match, settings)` |
| `ListAutoImportTargets` líneas 47-52 | `rules.autoImportCandidates(schedule, league.getSettings())`; el filtro de vinculados no cambia |
| `ReplayImportService` líneas 67-71 | `rules.replayWindow(jornada, match, settings)` → `fromEpoch()`, `marketClosedEpoch()` |
| `UpdateLeagueSettings`: `hasSeasonStarted(s, previous)` | `rules.hasSeasonStarted(s, previous)` |

`GetScheduleCommandHandler` y `DeclareLineupCommandHandler` hoy leen solo los ajustes: pasan a leer la `LeagueEntity` (misma consulta `findById`) para el resolver. `ReplayImportService.contextFor` ya recibe la liga.

- [ ] **Step 1: Adapt the tests** — `new JornadaWindowService(clock)` / el mock → `FormatRulesFixtures.standard(...)` en la construcción de cada consumidor. Ninguna aserción cambia.
- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dsurefire.failIfNoSpecifiedTests=false -Dtest='DraftCompletion*Test,GetScheduleCommandHandlerTest,DeclareLineupCommandHandlerTest,ListAutoImportTargetsCommandHandlerTest,ImportSeriesCommandHandlerTest,PrepareReplayImportCommandHandlerTest,UpdateLeagueSettings*Test'`
Expected: errores de compilación.

- [ ] **Step 3: Implement** la tabla.
- [ ] **Step 4: Run to verify they pass** — mismo comando. Expected: `BUILD SUCCESS`.
- [ ] **Step 5: Comprobar que no quedan consumidores directos**

Run: `grep -rln "JornadaWindowService" src/application/src/main/java`
Expected: exactamente `JornadaWindowService.java`, `StandardRules.java`, `ShiftScheduleCommandHandler.java`, `WindowReminderService.java`, `ReplayImportService.java` (solo por la constante `LEAGUE_ZONE`, si sigue usándola) y nada más. Si `ReplayImportService` ya no la usa, que no aparezca.

- [ ] **Step 6: Commit** — `refactor(calendario): alineación, import y calendario a través de LeagueFormatRules`

---

### Task 4: Verificación completa, documentación y PR

**Files:**
- Modify: `CLAUDE.md` (repo back)
- Create (vault): `C:\PokeFantasy\vault\70 Decisiones\ADR-022 Política por formato de liga.md`
- Modify (vault): `50 Features\Liga express.md` (Enlaces → Plan; `estado: en-curso`; PR)

- [ ] **Step 1: Suite completa con integración**

Run (Docker abierto): `./mvnw -B -ntp -f src/pom.xml clean verify`
Expected: `BUILD SUCCESS`, JaCoCo ≥ 80 %, tests de integración ejecutados (no saltados).

- [ ] **Step 2: `CLAUDE.md` §2 y §3**
  - §2, fila nueva: `| Reglas que dependen del formato de liga (mercado abierto, bloqueos, alineación, candidatos y ventana de replays, aplazable, temporada empezada, calendario) | LeagueFormatRules vía LeagueFormatRulesResolver (StandardRules) |`.
  - §2, fila de movimientos de equipo: "bloqueo hasta fin de jornada" → "bloqueo (según `LeagueFormatRules`)". Fila de ventanas: `JornadaWindowService` (formato normal, solo lo usa `StandardRules` y lo propio del formato normal).
  - §3, viñeta de ventanas y de bloqueo: añadir "a través de `StandardRules` (ADR-022)".
  - §6 "Una sola fuente de verdad": "ventanas en `JornadaWindowService`" → "reglas por formato en `LeagueFormatRules`".

- [ ] **Step 3: ADR-022** (plantilla `Plantillas/Plantilla Decisión.md`, `estado: aceptada`, `area: back`, `fecha: <hoy>`): contexto (la liga express no tiene jornada activa y cuatro servicios decidían por ella), decisión (interfaz + resolver, `StandardRules` delega en `JornadaWindowService`), alternativas descartadas (`if express` en cada servicio; entidad Torneo), consecuencias (un formato = una clase; `ShiftSchedule`, recordatorios y aviso de jornada completa siguen siendo del formato normal hasta el PR 2). Enlazar [[Liga express]], [[ADR-003 Ventanas de jornada en backend]], [[ADR-020 Bloqueo hasta fin de jornada]].

- [ ] **Step 4: Commit, push y PR**
  - Commit back: `docs: dueño de las reglas por formato de liga`.
  - Push de `feature/liga-express-reglas` y PR a `develop` por la API REST de GitHub. Título: `refactor: reglas por formato de liga (StandardRules)`. Cuerpo: qué mueve, "sin cambios de comportamiento", lista de tests movidos de `TeamTransferServiceTest` a `StandardRulesTest`, enlace a ADR-022; termina con `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.
  - Vault: ADR-022 + nota de la feature (PR en `prs_back`, `estado: en-curso`, Plan enlazado); `git pull`, commit y push a `main`.

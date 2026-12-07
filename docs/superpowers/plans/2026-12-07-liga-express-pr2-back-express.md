# Liga express, PR 2: backend del formato express — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que una liga se pueda crear (o pasar, hasta que termine el draft) como **Express**: torneo a una vuelta jugado un fin de semana, mercado abierto hasta el domingo 23:59, bloqueo hasta el próximo partido del dueño, protección de las alineaciones reveladas durante 2 h, import rápido y avisos propios.

**Architecture:** Segunda implementación de `LeagueFormatRules` (ADR-022): `ExpressRules`, creada por `LeagueFormatRulesResolver.forLeague(league)` para cada liga express con su `ExpressWeekend` y un `Clock`. El formato y el finde viven en `LeagueEntity` (`format`, `expressWeekend`); `null` = normal, sin migración. Lo que no es una regla de formato (retirar alineaciones rotas, job rápido, avisos del torneo) va en servicios propios que preguntan por el formato.

**Tech Stack:** Java 21, Spring Boot, Spring Data MongoDB (`MongoTemplate`), JUnit 5, Mockito, AssertJ, Testcontainers (infrastructure), Maven wrapper.

**Spec:** `C:\PokeFantasy\vault\50 Features\Liga express.md` (reglas de negocio validadas el 2026-12-07) y `C:\PokeFantasy\vault\70 Decisiones\ADR-022 Política por formato de liga.md` (incluye el pendiente de la API de bloqueo).

## Global Constraints

- **El formato normal no cambia.** Los tests existentes solo se tocan por firmas nuevas (`lockedMessage`, `requireLineupOpen`, `ReplayWindow`, `ReplayImportContext`, `releaseToBench`, `ListAutoImportTargetsCommand`, `createLeague`); ninguna aserción se relaja. `StandardRules` sigue llamando a los mismos métodos de `JornadaWindowService`.
- Horas en `Europe/Madrid` (`JornadaWindowService.LEAGUE_ZONE`). Torneo: **sábado 00:00 a domingo 23:59** (fin exclusivo: lunes 00:00). Replays válidos: **sábado 00:00 a lunes 23:59** (fin exclusivo: martes 00:00).
- Protección de alineación: las dos reveladas, partido `PENDING` y **menos de 2 h** desde el revelado (instante de revelado = `submittedAt` más tardío de las dos `MatchLineup`). Con 2 h exactas ya no protege.
- **Un partido revelado y protegido por jugador a la vez**; caducado (2 h) o con resultado, deja de contar.
- Alineación sin revelar que pierde un Pokémon: se retira y push al dueño.
- Formato cambiable **hasta que exista calendario** (fin del draft); finde movible **mientras no haya ningún resultado**.
- Import rápido: job aparte, `schedule.express-auto-import-ms` (por defecto `180000`), solo ligas express con el torneo en curso y solo partidos revelados sin resultado. El normal sigue en `schedule.replay-auto-import-ms` (1 200 000).
- Pushes express: "Empieza el torneo" el **sábado 9:00**, "Quedan 3 h" el **domingo 21:00**; el aviso de jornada completa solo sale al terminar **todo** el torneo.
- Sin tipos nuevos de `ActivityEventType` (un front viejo da 400 con un tipo desconocido).
- Compatibilidad: front y APK actuales crean ligas sin `format` → normal. Campos nuevos de respuesta solo se añaden.
- Rama `feature/liga-express-back` desde `develop` actualizado; PR a `develop`. Antes de push: `./mvnw -B -ntp -f src/pom.xml clean verify` con Docker abierto (gate JaCoCo 80 %). `JAVA_HOME` a un JDK ≥ 21.
- Commits con `git commit -F <archivo>` (UTF-8 sin BOM), terminados en `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Test de una clase: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest=<Clase> -Dsurefire.failIfNoSpecifiedTests=false` (cambiar `-pl` por `infrastructure` o `api-rest` según el módulo).

## Review Focus

1. **Robo de un Pokémon de una alineación sin revelar justo antes de que el rival declare**: la alineación se retira antes de que el rival pueda revelar con ella; nunca queda revelada una alineación con un Pokémon ajeno. Test en Task 4 (`steal_deUnaAlineacionSinRevelar_laRetiraYAvisa`).
2. **Trade propuesto antes del revelado y aceptado después**: `RespondToTrade` responde 409 con el mensaje de protección. Test en Task 3 (`isLocked_enAlineacionRevelada_protegidoMenosDe2h`) y en Task 4 (`respondToTrade_conPickProtegido_409`).
3. **Dueño sin partidos pendientes con un Pokémon recién fichado**: sigue bloqueado hasta el final del torneo, sin excepción. Test en Task 3 (`isLocked_dueñoSinPartidosPendientes_bloqueado`).
4. **Mover el finde con alineaciones ya declaradas**: se borran y se avisa a sus dueños; la protección no sobrevive al cambio. Test en Task 5 (`moverFinde_borraAlineacionesYAvisa`).
5. **Bo1 con una partida subida antes del revelado**: no cuenta; cuenta la primera subida después. Test en Task 3 (`replayWindow_bo1CuentaDesdeElRevelado`) apoyado en `ReplayCandidates.autoPick`, que ya filtra por `marketClosedEpoch`.

---

## File Structure

`domain/.../dto/LeagueFormat.java` — enum `STANDARD`, `EXPRESS`.
`domain/.../repository/entity/`
- `LeagueEntity.java` — `format`, `expressWeekend` (ISO del sábado), `isExpress()`.
- `DraftPick.java` — `lockedUntilMatchesPlayed`.
- `ScheduleEntity.java` — `Match.revealedAt()`; `expressStartReminderSentFor`, `expressEndReminderSentFor`.
`domain/.../repository/LeagueRepository.java` (+ `infrastructure/.../LeagueRepositoryImpl.java`) — `findExpressInPlay`.
`domain/.../request/league/` — `CreateLeagueRequest` (+ `format`, `expressWeekend`), `UpdateLeagueFormatRequest` (nuevo).
`domain/.../response/` — `LeagueResponse`, `LeagueDetailResponse`, `ScheduleResponse` (+ formato, finde, `protectedUntil`).
`application/.../league/format/`
- `ExpressWeekend.java` — fechas del torneo y validación del sábado.
- `ExpressRules.java` — reglas express (no es `@Service`: una instancia por liga).
- `LeagueFormatRules.java`, `StandardRules.java`, `LeagueFormatRulesResolver.java`, `ReplayWindow.java` — ajustes de firma.
`application/.../commands/schedule/`
- `RoundRobinScheduler.java` — `generateSingleLeg`.
- `LineupWithdrawalService.java` — retira alineaciones rotas.
- `ExpressReminderService.java` — avisos del torneo.
- `ListAutoImportTargetsCommand(Handler)`, `ListDueWindowRemindersCommandHandler`, `SendWindowRemindersCommandHandler`, `JornadaCompletionNotifier`, `ShiftScheduleCommandHandler`, `GetScheduleCommandHandler`, `DeclareLineupCommandHandler`, `ReplayImportService`, `replay/ReplayImportContext`, `replay/ReplayCandidates`, `ScheduleFacade`.
`application/.../commands/league/` — `CreateLeagueCommand(Handler)`, `UpdateLeagueFormatCommand(Handler)` (nuevos), `LeagueFacade`, `GetLeagueDetailCommandHandler`, `GetMyLeaguesCommandHandler`.
`application/.../team/TeamTransferService.java` — retirada de alineaciones y `releaseToBench(Market, DraftPick)`.
`api-rest/.../LeagueController.java`, `ReplayAutoImportJob.java`.

---

### Task 1: Modelo, finde y calendario a una vuelta

**Files:**
- Create: `domain/src/main/java/com/villu/pokefantasy/dto/LeagueFormat.java`
- Create: `application/src/main/java/com/villu/pokefantasy/league/format/ExpressWeekend.java`
- Modify: `LeagueEntity.java`, `DraftPick.java`, `ScheduleEntity.java`, `RoundRobinScheduler.java`
- Test: `application/src/test/java/com/villu/pokefantasy/league/format/ExpressWeekendTest.java`, `commands/schedule/RoundRobinSchedulerTest.java`

**Interfaces:**
- Produces:
  - `enum LeagueFormat { STANDARD, EXPRESS }`
  - `LeagueEntity`: `LeagueFormat format` (null = normal), `String expressWeekend`, `boolean isExpress()` (`format == EXPRESS`; no es getter de bean, no se persiste).
  - `DraftPick`: `Integer lockedUntilMatchesPlayed` — express: bloqueado mientras el dueño tenga menos partidos con resultado que este número. null = sin bloqueo express. Los constructores existentes lo dejan a null (añadirlo al final del `@AllArgsConstructor` y pasar `null` en el constructor de compatibilidad).
  - `ScheduleEntity.Match`: `Instant revealedAt()` — `submittedAt` más tardío si `lineupsRevealed()`, si no null (si algún `submittedAt` es null, el otro).
  - `ScheduleEntity`: `String expressStartReminderSentFor`, `String expressEndReminderSentFor` (ISO del sábado del que ya se avisó).
  - `RoundRobinScheduler.generateSingleLeg(List<String> players): List<Jornada>` — solo la primera vuelta, sin fechas.
  - `record ExpressWeekend(LocalDate saturday)`:
    - `static ExpressWeekend of(String isoSaturday)`
    - `LocalDateTime start()` sábado 00:00 · `LocalDateTime end()` lunes 00:00 (exclusivo) · `LocalDateTime lastMinute()` domingo 23:59 · `LocalDateTime replaysUntil()` martes 00:00 (exclusivo)
    - `boolean isPlaying(LocalDateTime now)` → `!now.isBefore(start()) && now.isBefore(end())`
    - `static ExpressWeekend requireValid(String isoSaturday, LocalDate today)` → `IllegalArgumentException("Elige el sábado del fin de semana del torneo.")` si es null, no parsea o no es sábado; `IllegalArgumentException("Ese fin de semana ya ha pasado.")` si el domingo es anterior a `today`.

- [ ] **Step 1: Tests que fallan**

```java
// ExpressWeekendTest
@Test void fechas_delTorneo() {
    ExpressWeekend w = ExpressWeekend.of("2026-12-12");
    assertThat(w.start()).isEqualTo(LocalDateTime.of(2026, 12, 12, 0, 0));
    assertThat(w.end()).isEqualTo(LocalDateTime.of(2026, 12, 14, 0, 0));
    assertThat(w.lastMinute()).isEqualTo(LocalDateTime.of(2026, 12, 13, 23, 59));
    assertThat(w.replaysUntil()).isEqualTo(LocalDateTime.of(2026, 12, 15, 0, 0));
}
@Test void isPlaying_bordes() {
    ExpressWeekend w = ExpressWeekend.of("2026-12-12");
    assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 11, 23, 59))).isFalse();
    assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 12, 0, 0))).isTrue();
    assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 13, 23, 59, 59))).isTrue();
    assertThat(w.isPlaying(LocalDateTime.of(2026, 12, 14, 0, 0))).isFalse();
}
@Test void requireValid_noSabado_400() {
    assertThatThrownBy(() -> ExpressWeekend.requireValid("2026-12-11", LocalDate.of(2026, 12, 7)))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("Elige el sábado del fin de semana del torneo.");
    assertThatThrownBy(() -> ExpressWeekend.requireValid(null, LocalDate.of(2026, 12, 7)))
        .hasMessage("Elige el sábado del fin de semana del torneo.");
    assertThatThrownBy(() -> ExpressWeekend.requireValid("sábado", LocalDate.of(2026, 12, 7)))
        .hasMessage("Elige el sábado del fin de semana del torneo.");
}
@Test void requireValid_pasado_400_yElDomingoEnCursoVale() {
    assertThatThrownBy(() -> ExpressWeekend.requireValid("2026-12-05", LocalDate.of(2026, 12, 7)))
        .hasMessage("Ese fin de semana ya ha pasado.");
    assertThat(ExpressWeekend.requireValid("2026-12-05", LocalDate.of(2026, 12, 6)).saturday())
        .isEqualTo(LocalDate.of(2026, 12, 5));
}

// RoundRobinSchedulerTest
@Test void generateSingleLeg_unaVueltaSinFechas() {
    List<Jornada> j = RoundRobinScheduler.generateSingleLeg(List.of("a", "b", "c", "d"));
    assertThat(j).hasSize(3);
    assertThat(j).allMatch(x -> x.getStartDate() == null);
    assertThat(j.stream().flatMap(x -> x.getMatches().stream())).hasSize(6);
}
@Test void generateSingleLeg_impares_conBye() {
    List<Jornada> j = RoundRobinScheduler.generateSingleLeg(List.of("a", "b", "c"));
    assertThat(j).hasSize(3);
    assertThat(j.stream().flatMap(x -> x.getMatches().stream())).hasSize(3);
}
```

Añadir también en `ExpressWeekendTest` (o un test de dominio si se prefiere) `revealedAt_elMasTardio`: dos `MatchLineup` con `submittedAt` 10:00 y 10:05 → `revealedAt()` 10:05; con una sola → null.

- [ ] **Step 2: Ejecutar y ver que fallan** — `-Dtest=ExpressWeekendTest,RoundRobinSchedulerTest`. Expected: no compila (`ExpressWeekend`, `generateSingleLeg` no existen).
- [ ] **Step 3: Implementar** lo de Interfaces. `generateSingleLeg` reutiliza `generateLeg(list, n, n - 1, 1, null)` con el BYE añadido como en `generate`.
- [ ] **Step 4: Ejecutar** el mismo comando. Expected: `BUILD SUCCESS`.
- [ ] **Step 5: Commit** `feat(liga): formato express en el modelo y finde del torneo`.

---

### Task 2: Firmas de las reglas preparadas para express (sin cambio en el normal)

Resuelve el pendiente de ADR-022: el mensaje de bloqueo necesita el calendario, la alineación necesita saber quién declara, la ventana de replays necesita cota superior propia y el calendario necesita el fin de la protección.

**Files:**
- Modify: `LeagueFormatRules.java`, `StandardRules.java`, `ReplayWindow.java`, `TeamTransferService.java`, `DeclareLineupCommandHandler.java`, `ReplayImportService.java`, `replay/ReplayImportContext.java`, `replay/ReplayCandidates.java`
- Test: `StandardRulesTest.java`, `ReplayCandidatesTest.java`, `ScheduleFacadeTest.java` (constructores), `TeamTransferServiceTest.java`, `DeclareLineupCommandHandlerTest.java` (solo firmas)

**Interfaces:**
- Produces (en `LeagueFormatRules`):
  - `String lockedMessage(DraftPick pick, ScheduleEntity schedule)` (antes sin `schedule`).
  - `void requireLineupOpen(ScheduleEntity schedule, Jornada jornada, Match match, LeagueSettings settings, String username)` (antes sin `username`).
  - `Optional<Instant> protectedUntil(Match match)` — fin de la protección de la alineación si está vigente; `StandardRules` → `Optional.empty()`.
  - `record ReplayWindow(Long fromEpoch, Long untilEpoch, Long marketClosedEpoch)`; `StandardRules.replayWindow` → `untilEpoch = fromEpoch == null ? null : fromEpoch + ReplayCandidates.WEEK_SECONDS`.
  - `ReplayImportContext` gana `Long untilEpoch` justo después de `fromEpoch`; `ReplayCandidates.check` usa `replay.uploadtime() >= ctx.untilEpoch()` en vez de `ctx.fromEpoch() + WEEK_SECONDS` (filtro solo si `fromEpoch != null`, como hoy).

- [ ] **Step 1: Tests que fallan**

```java
// StandardRulesTest
@Test void replayWindow_hastaOchoDiasDespuesDelLunes() {
    // jornada con startDate "2026-12-12" (sábado): lunes 2026-12-07 00:00 Madrid
    ReplayWindow w = rules.replayWindow(jornadaConFecha("2026-12-12"), match, settings);
    assertThat(w.untilEpoch()).isEqualTo(w.fromEpoch() + ReplayCandidates.WEEK_SECONDS);
}
@Test void protectedUntil_siempreVacio() {
    assertThat(rules.protectedUntil(matchRevelado())).isEmpty();
}
```
Ajustar los tests existentes de `lockedMessage` y `requireLineupOpen` a las firmas nuevas (mismo texto esperado). En `ReplayCandidatesTest`, los contextos pasan `untilEpoch = fromEpoch + WEEK_SECONDS`; las aserciones no cambian.

- [ ] **Step 2: Ejecutar y ver que falla** — `-Dtest=StandardRulesTest`. Expected: no compila.
- [ ] **Step 3: Implementar** las firmas y propagarlas: `TeamTransferService.requireUnlocked` pasa `schedule` a `lockedMessage`; `DeclareLineupCommandHandler` pasa `command.username()`; `ReplayImportService` pasa `window.untilEpoch()`.
- [ ] **Step 4: Ejecutar** `./mvnw -B -ntp -f src/pom.xml test -pl application -am`. Expected: `BUILD SUCCESS`, sin tests saltados nuevos.
- [ ] **Step 5: Commit** `refactor(reglas): firmas de bloqueo, alineacion y replays listas para express`.

---

### Task 3: `ExpressRules` y el resolver

**Files:**
- Create: `application/src/main/java/com/villu/pokefantasy/league/format/ExpressRules.java`
- Modify: `LeagueFormatRulesResolver.java`
- Test: `league/format/ExpressRulesTest.java`, `league/format/LeagueFormatRulesResolverTest.java`

**Interfaces:**
- Consumes: Task 1 (`ExpressWeekend`, `LeagueFormat`, `DraftPick.lockedUntilMatchesPlayed`, `Match.revealedAt()`, `RoundRobinScheduler.generateSingleLeg`), Task 2 (firmas).
- Produces:
  - `public ExpressRules(ExpressWeekend weekend, Clock clock)`; `static final Duration PROTECTION = Duration.ofHours(2)`; `now = LocalDateTime.now(clock)` (el `Clock` va en `LEAGUE_ZONE`).
  - `LeagueFormatRulesResolver`: constructor `@Autowired public (StandardRules standard)` → `this(standard, Clock.system(LEAGUE_ZONE))`; constructor de paquete `(StandardRules, Clock)` para tests. `FormatRulesFixtures` (test, `league.format`) gana `public static LeagueFormatRulesResolver at(JornadaWindowService windows, Clock clock)` para los tests de handlers de otros paquetes. `forLeague(league)`: `league != null && league.isExpress()` → `new ExpressRules(ExpressWeekend.of(league.getExpressWeekend()), clock)`; liga express sin finde → `IllegalStateException("La liga express no tiene fin de semana.")`; el resto → `standard`.

Comportamiento de `ExpressRules` (`settings` se ignora salvo donde se diga):

| Método | Express |
|---|---|
| `generateSchedule` | `RoundRobinScheduler.generateSingleLeg(players)` |
| `isMarketOpen` (las dos ventanas) | `now.isBefore(weekend.end())` (el draft completado ya lo exige `openMarket`) |
| `marketDeadline` | `Optional.of(weekend.lastMinute())` |
| `lockOnEntry` | `lockedUntilMatchesPlayed = jugados(dueño) + 1`; `lockedThroughJornada = null`; `lockedUntil = null` |
| `isLocked` | `(lockedUntilMatchesPlayed != null && jugados(dueño) < lockedUntilMatchesPlayed) \|\| protegido(pick)` |
| `lockedMessage` | protegido → `"'X' está en una alineación revelada: no se puede mover hasta que haya resultado (o hasta las HH:mm)."`; si no → `"'X' está bloqueado hasta que <dueño> juegue su próximo partido."` |
| `requireLineupOpen` | ver abajo |
| `isLineupOpen` | `now.isBefore(weekend.end())` |
| `isLineupPending` | `false` |
| `lineupOpensAt` | `Optional.empty()` (se declara desde que hay calendario) |
| `autoImportCandidates` | si `now` está en `[start, replaysUntil)`: partidos de todas las jornadas `PENDING` y `lineupsRevealed()`; si no, vacío |
| `replayWindow` | `fromEpoch = start`, `untilEpoch = replaysUntil`, `marketClosedEpoch = match.revealedAt()` en segundos (null sin revelar) |
| `protectedUntil` | revelado, `PENDING` y `now < revealedAt + PROTECTION` → `revealedAt + PROTECTION` |
| `isShiftable` | `false` |
| `hasSeasonStarted` | `!now.isBefore(weekend.start())` |

`jugados(u)` = partidos `COMPLETED` del calendario con `u` como `player1` o `player2`. `protegido(pick)` = existe partido con `protectedUntil` presente cuya alineación del lado de `pick.getUsername()` contiene `pick.getPokemonName()` (sin distinguir mayúsculas). `HH:mm` del mensaje = fin de la protección en `LEAGUE_ZONE`.

`requireLineupOpen(schedule, jornada, match, settings, username)`, en este orden:
1. `match.getStatus() != PENDING` → `IllegalStateException("Solo se puede declarar la alineación de un partido pendiente.")`
2. `!now.isBefore(weekend.end())` → `IllegalStateException("El torneo ha terminado.")`
3. Si declarar revela (el rival ya envió la suya y la de `username` es null): si `username` tiene otro partido con `protectedUntil` presente → `IllegalStateException("Ya tienes otro partido con las alineaciones reveladas y sin resultado: juégalo antes.")`; si lo tiene el rival → `IllegalStateException("<rival> tiene otro partido con las alineaciones reveladas y sin resultado: espera a que lo juegue.")`.

- [ ] **Step 1: Tests que fallan** (`ExpressRulesTest`, finde `2026-12-12`, `Clock.fixed(...)` en `LEAGUE_ZONE`; helper `rulesAt(LocalDateTime)`):
  - `isMarketOpen_hastaElDomingo2359`: viernes 20:00 y domingo 23:59 → true; lunes 00:00 → false.
  - `lockOnEntry_bloqueaHastaElProximoPartido`: dueño con 1 partido `COMPLETED` → `lockedUntilMatchesPlayed == 2`, `lockedThroughJornada` null; `isLocked` true; tras marcar otro partido suyo `COMPLETED` → false.
  - `isLocked_dueñoSinPartidosPendientes_bloqueado`: todos sus partidos jugados (`lockedUntilMatchesPlayed = jugados + 1`) → true.
  - `isLocked_enAlineacionRevelada_protegidoMenosDe2h`: revelado a las 10:00 con el pick en la alineación; a las 11:59 → true y mensaje `"'Pikachu' está en una alineación revelada: no se puede mover hasta que haya resultado (o hasta las 12:00)."`; a las 12:00 → false.
  - `isLocked_soloUnaDeclarada_noProtege`: solo el dueño declaró → false.
  - `isLocked_partidoConResultado_noProtege`.
  - `lockedMessage_bloqueoPorPartido`: `"'Pikachu' está bloqueado hasta que ash juegue su próximo partido."`
  - `requireLineupOpen_ordenDeMensajes`: partido `COMPLETED` → mensaje 1; lunes 00:00 con partido pendiente → mensaje 2. `requireLineupOpen_antesDelFinde_ok`: viernes con partido pendiente no lanza (la nota: "sin esperar a ningún cierre").
  - `requireLineupOpen_otroReveladoProtegido_409` (declarante y rival, dos mensajes) y `requireLineupOpen_otroReveladoCaducado_ok` (revelado hace 2 h exactas).
  - `requireLineupOpen_noRevela_sinLimite`: el rival no ha declarado → no lanza aunque el declarante tenga otro revelado protegido.
  - `autoImportCandidates_soloReveladosEnElFinde`: sábado → solo el revelado pendiente; lunes 23:00 → igual; martes 00:00 y viernes → vacío.
  - `replayWindow_bo1CuentaDesdeElRevelado`: `fromEpoch` = sábado 00:00, `untilEpoch` = martes 00:00, `marketClosedEpoch` = `revealedAt` en segundos.
  - `generateSchedule_unaVuelta`, `isShiftable_false`, `hasSeasonStarted_desdeElSabado`, `isLineupOpen_hastaElDomingo2359` (viernes true, lunes 00:00 false), `lineupOpensAt_vacio`.
  - `LeagueFormatRulesResolverTest`: `express_devuelveExpressRules`, `expressSinFinde_409`, y los dos de hoy (`null` y normal → `StandardRules`).
- [ ] **Step 2: Ejecutar y ver que fallan** — `-Dtest=ExpressRulesTest,LeagueFormatRulesResolverTest`. Expected: no compila.
- [ ] **Step 3: Implementar** `ExpressRules` según la tabla y el resolver.
- [ ] **Step 4: Ejecutar** el mismo comando y después `-pl application -am` entero. Expected: `BUILD SUCCESS`.
- [ ] **Step 5: Commit** `feat(reglas): ExpressRules`.

---

### Task 4: Retirar alineaciones que pierden un Pokémon

Una alineación sin revelar no puede quedarse con un Pokémon que su dueño ya no tiene. Se aplica en los dos formatos: en el normal no puede pasar (la alineación se declara con el mercado cerrado), así que no cambia nada.

**Files:**
- Create: `application/src/main/java/com/villu/pokefantasy/commands/schedule/LineupWithdrawalService.java`
- Modify: `TeamTransferService.java`, `ReleasePokemonCommandHandler.java`
- Test: `commands/schedule/LineupWithdrawalServiceTest.java`, `team/TeamTransferServiceTest.java`, `ReleasePokemonCommandHandlerTest.java`, `RespondToTradeCommandHandlerTest.java`, `StealPokemonCommandHandlerTest.java`

**Interfaces:**
- Consumes: Task 3 (`ExpressRules` para el test de trade protegido).
- Produces:
  - `LineupWithdrawalService(ScheduleRepository, UserRepository, PushNotificationPort)`; `void withdrawContaining(ScheduleEntity schedule, String leagueId, String owner, String pokemonName)`: en cada partido `PENDING` **sin revelar** donde la alineación del lado de `owner` contiene `pokemonName` (sin distinguir mayúsculas), la pone a null. Si cambió algo, guarda el calendario y manda a `owner` `PushMessage.lineups(leagueId, matchId, "Alineación anulada", "Ya no tienes a " + pokemonName + ": vuelve a declarar tu alineación.")` (sin tokens, no avisa, como `DeclareLineupCommandHandler.notify`).
  - `TeamTransferService` recibe `LineupWithdrawalService`; `transfer` (dueño anterior), `replaceWithBench` (el que sale) y `releaseToBench(Market market, DraftPick pick)` (firma nueva; antes `(DraftEntity, DraftPick)`) llaman a `withdrawContaining` con `market.schedule()` y `market.league().getId()`.

- [ ] **Step 1: Tests que fallan**
  - `LineupWithdrawalServiceTest`: `retiraLaAlineacionSinRevelarQueLoContiene` (guarda y push con el texto exacto); `noTocaAlineacionesReveladas`; `noTocaPartidosJugados`; `sinCambios_noGuardaNiAvisa`; `ignoraMayusculas`.
  - `TeamTransferServiceTest`: `transfer_retiraLaAlineacionDelAnteriorDueño`, `replaceWithBench_retiraLaDelQueSale`, `releaseToBench_retira` (verifican la llamada a `withdrawContaining` con dueño y nombre).
  - `StealPokemonCommandHandlerTest.steal_deUnaAlineacionSinRevelar_laRetiraYAvisa` con `TeamTransferService` real y `LineupWithdrawalService` real sobre mocks de repositorio.
  - `RespondToTradeCommandHandlerTest.respondToTrade_conPickProtegido_409`: liga express (resolver con `Clock` fijo), pick del proponente en una alineación revelada hace 30 min → 409 con el mensaje de protección y nada guardado.
- [ ] **Step 2: Ejecutar y ver que fallan.** Expected: no compila / fallan las verificaciones.
- [ ] **Step 3: Implementar.** `ReleasePokemonCommandHandler` pasa `market` a `releaseToBench`.
- [ ] **Step 4: Ejecutar** `-pl application -am` entero. Expected: `BUILD SUCCESS`.
- [ ] **Step 5: Commit** `feat(mercado): retirar la alineacion que pierde un Pokemon`.

---

### Task 5: Crear liga express, `PUT /format` y respuestas

**Files:**
- Create: `domain/.../request/league/UpdateLeagueFormatRequest.java`, `application/.../commands/league/UpdateLeagueFormatCommand.java`, `UpdateLeagueFormatCommandHandler.java`
- Modify: `CreateLeagueRequest.java`, `CreateLeagueCommand.java`, `CreateLeagueCommandHandler.java`, `LeagueFacade.java`, `LeagueController.java`, `LeagueResponse.java`, `LeagueDetailResponse.java`, `GetLeagueDetailCommandHandler.java`, `GetMyLeaguesCommandHandler.java`, `ScheduleResponse.java`, `GetScheduleCommandHandler.java`, `ShiftScheduleCommandHandler.java`
- Test: `CreateLeagueCommandHandlerTest`, `UpdateLeagueFormatCommandHandlerTest` (nuevo), `GetLeagueDetailCommandHandlerTest`, `GetMyLeaguesCommandHandlerTest`, `GetScheduleCommandHandlerTest`, `ShiftScheduleCommandHandlerTest`, `api-rest/.../LeagueControllersTest`

**Interfaces:**
- Consumes: Task 1 (`ExpressWeekend.requireValid`, `LeagueEntity.format/expressWeekend`), Task 3 (resolver, `protectedUntil`).
- Produces:
  - `CreateLeagueRequest`: `LeagueFormat format`, `String expressWeekend` (opcionales). `CreateLeagueCommand(String name, String creatorUsername, LeagueFormat format, String expressWeekend)`. `LeagueFacade.createLeague(name, creator, format, expressWeekend)`.
  - Handler de crear: `EXPRESS` → `ExpressWeekend.requireValid(expressWeekend, LocalDate.now(LEAGUE_ZONE))` y guarda formato y finde; `null`/`STANDARD` → guarda `format = STANDARD`, `expressWeekend = null` (ignora el finde).
  - `PUT /v1/leagues/{leagueId}/format` → 204; body `UpdateLeagueFormatRequest { LeagueFormat format; String expressWeekend; }`. `UpdateLeagueFormatCommand(String leagueId, LeagueFormat format, String expressWeekend, String requestingUsername)`; `LeagueFacade.updateFormat(...)`.
  - Handler de formato (`LeagueAdminGuard.requireLeagueAdmin`, `ScheduleRepository`, `LeagueRepository`, `LeaguePushTokens`, `PushNotificationPort`), en este orden:
    1. `format == null` → `IllegalArgumentException("Indica el formato de la liga.")`
    2. formato distinto del actual (null = `STANDARD`) y ya hay calendario → `IllegalStateException("El formato solo se puede cambiar hasta que termine el draft.")`
    3. `EXPRESS` → `requireValid(expressWeekend, hoy)`. Si hay calendario y el finde cambia: algún partido `COMPLETED` → `IllegalStateException("Solo se puede mover el torneo si no hay ningún resultado.")`; si no, borra todas las alineaciones de partidos pendientes, guarda el calendario, push `"Alineación anulada"` / `"Se ha movido el torneo: vuelve a declarar tu alineación."` (`PushMessage.schedule`) a quien tenía alguna, y `"Torneo movido"` / `"<liga>: el torneo pasa al fin de semana del dd/MM."` a los miembros menos el admin.
    4. `STANDARD` → `expressWeekend = null`.
    5. Guarda la liga. Sin `ActivityEvent`.
  - `LeagueResponse`, `LeagueDetailResponse`: `LeagueFormat format` (nunca null: null → `STANDARD`), `String expressWeekend`.
  - `ScheduleResponse`: `LeagueFormat format`, `String expressWeekend`; `MatchResponse.protectedUntil` (`String`, `Instant.toString()`; null si no hay protección).
  - `ShiftScheduleCommandHandler`: tras el guard de admin, liga express → `IllegalStateException("En una liga express el torneo se mueve desde el formato de la liga.")`.

- [ ] **Step 1: Tests que fallan**
  - `CreateLeagueCommandHandlerTest`: `crearExpress_guardaFormatoYFinde` (sábado siguiente a hoy); `crearExpress_sinFinde_400`; `crearNormal_ignoraElFinde`; los de hoy pasan `null, null`.
  - `UpdateLeagueFormatCommandHandlerTest`: `sinFormato_400`; `noAdmin_403` (lo da el guard); `cambiarFormatoConCalendario_409`; `pasarAExpressAntesDelDraft_guarda`; `pasarANormal_borraElFinde`; `moverFinde_conResultado_409`; `moverFinde_borraAlineacionesYAvisa` (dos jugadores con alineación, uno revelado: las dos a null, push a los dos y a la liga); `mismoFinde_noTocaElCalendario`.
  - `GetScheduleCommandHandlerTest`: `express_devuelveFormatoFindeYProtectedUntil`; `normal_formatoStandardSinProtected`.
  - Detalle y "mis ligas": `format` `STANDARD` para una liga con `format` null; `EXPRESS` y finde para una express.
  - `ShiftScheduleCommandHandlerTest.ligaExpress_409`.
  - `LeagueControllersTest`: `createLeague_pasaFormatoYFinde`; `updateFormat_returns204` (verifica el comando).
- [ ] **Step 2: Ejecutar y ver que fallan.**
- [ ] **Step 3: Implementar.**
- [ ] **Step 4: Ejecutar** `./mvnw -B -ntp -f src/pom.xml test -pl api-rest -am`. Expected: `BUILD SUCCESS`.
- [ ] **Step 5: Commit** `feat(liga): crear liga express y cambiar formato o finde`.

---

### Task 6: Import rápido de las ligas express

**Files:**
- Modify: `LeagueRepository.java`, `infrastructure/.../LeagueRepositoryImpl.java`, `ListAutoImportTargetsCommand.java`, `ListAutoImportTargetsCommandHandler.java`, `ScheduleFacade.java`, `api-rest/.../ReplayAutoImportJob.java`
- Test: `infrastructure/.../LeagueRepositoryImplTest.java`, `ListAutoImportTargetsCommandHandlerTest.java`, `ScheduleFacadeTest.java`, `api-rest/.../ReplayAutoImportJobTest.java`

**Interfaces:**
- Consumes: Task 3 (`autoImportCandidates` express).
- Produces:
  - `LeagueRepository.findExpressInPlay(Collection<String> saturdays): List<LeagueEntity>` — `format == "EXPRESS"` y `expressWeekend` en `saturdays`.
  - `record ListAutoImportTargetsCommand(LeagueFormat format)`; `ScheduleFacade.autoImportTargets(LeagueFormat format)`.
  - Handler: `STANDARD` → el recorrido de hoy saltándose las ligas `isExpress()`; `EXPRESS` → `findExpressInPlay` con hoy, ayer y anteayer (`LocalDate.now(LEAGUE_ZONE)`, ISO), calendario de cada una y `autoImportCandidates`; el filtro de Showdown vinculado es el mismo para los dos.
  - `ReplayAutoImportJob`: `importReplays()` → `STANDARD`; nuevo `importExpressReplays()` con `@Scheduled(initialDelayString = "${schedule.express-auto-import-ms:180000}", fixedDelayString = "${schedule.express-auto-import-ms:180000}")` → `EXPRESS`; el bucle común en un método privado `importAll(LeagueFormat)`.

- [ ] **Step 1: Tests que fallan**
  - `LeagueRepositoryImplTest.findExpressInPlay_soloExpressDelFinde` (Testcontainers): express del sábado buscado, express de otro finde y normal → solo la primera.
  - `ListAutoImportTargetsCommandHandlerTest`: `standard_saltaLasExpress`; `express_soloLigasEnJuego` (captura los sábados pedidos: contiene hoy) ; los de hoy pasan `STANDARD`.
  - `ReplayAutoImportJobTest`: `importExpressReplays_pideLasExpress`; los de hoy verifican `STANDARD`.
- [ ] **Step 2: Ejecutar y ver que fallan.**
- [ ] **Step 3: Implementar.**
- [ ] **Step 4: Ejecutar** `./mvnw -B -ntp -f src/pom.xml test -pl api-rest,infrastructure -am` (Docker abierto). Expected: `BUILD SUCCESS`, tests de infrastructure ejecutados.
- [ ] **Step 5: Commit** `feat(import): job rapido para las ligas express`.

---

### Task 7: Avisos del torneo

**Files:**
- Create: `application/src/main/java/com/villu/pokefantasy/commands/schedule/ExpressReminderService.java`
- Modify: `ListDueWindowRemindersCommandHandler.java`, `SendWindowRemindersCommandHandler.java`, `JornadaCompletionNotifier.java`
- Test: `ExpressReminderServiceTest.java` (nuevo), `ListDueWindowRemindersCommandHandlerTest.java` y `SendWindowRemindersCommandHandlerTest.java` (crear si no existen), `JornadaCompletionNotifierTest.java`

**Interfaces:**
- Consumes: Task 1 (`ExpressWeekend`, `expressStartReminderSentFor`, `expressEndReminderSentFor`).
- Produces:
  - `ExpressReminderService(LeaguePushTokens, PushNotificationPort)` público con `Clock.system(LEAGUE_ZONE)` y constructor de paquete con `Clock` (patrón de `JornadaWindowService`).
  - `boolean isDue(LeagueEntity league, ScheduleEntity schedule)` y `boolean sendDue(LeagueEntity league, ScheduleEntity schedule)` (marca sin guardar, como `WindowReminderService.sendDue`).
  - Avisos (solo con `now < weekend.end()`, una vez por sábado: `sentFor == expressWeekend` → ya enviado):
    - Inicio: `now >= sábado 09:00` → `PushMessage.schedule(leagueId, "Empieza el torneo", "<liga>: ya puedes declarar alineaciones y jugar hasta el domingo a las 23:59.")`, marca `expressStartReminderSentFor`.
    - Final: `now >= domingo 21:00` y algún partido `PENDING` → `PushMessage.schedule(leagueId, "⏰ Quedan 3 h de torneo", "<liga>: el torneo acaba hoy a las 23:59.")`, marca `expressEndReminderSentFor`.
  - `ListDueWindowReminders` / `SendWindowReminders`: liga express → `ExpressReminderService`; normal → `WindowReminderService` como hoy.
  - `JornadaCompletionNotifier.notifyIfCompleted`: liga express → solo cuando **todos** los partidos del calendario están `COMPLETED`: `PushMessage.teams(leagueId, "Torneo terminado", "<liga>: ya están todos los resultados.")` y marca la jornada; si no, ni avisa ni marca.

- [ ] **Step 1: Tests que fallan**
  - `ExpressReminderServiceTest`: `inicio_elSabadoALas9` (08:59 no; 09:00 sí; segunda vez no); `final_elDomingoALas21_conPendientes`; `final_sinPendientes_noAvisa`; `trasElTorneo_nada`; `moverFinde_reactivaLosAvisos` (`sentFor` de otro sábado → vuelve a avisar).
  - `ListDue…`/`SendWindow…`: `express_usaExpressReminderService`, `normal_usaWindowReminderService`.
  - `JornadaCompletionNotifierTest`: `express_jornadaCompletaConTorneoPendiente_noAvisa`; `express_ultimoResultado_avisaFinDelTorneo`.
- [ ] **Step 2: Ejecutar y ver que fallan.**
- [ ] **Step 3: Implementar.**
- [ ] **Step 4: Ejecutar** `-pl application -am` entero. Expected: `BUILD SUCCESS`.
- [ ] **Step 5: Commit** `feat(push): avisos del torneo express`.

---

### Task 8: Documentación, verify y PR

**Files:**
- Modify: `C:\PokeFantasy\pokefantasy\CLAUDE.md` (§2 filas de `ExpressRules`, `ExpressWeekend`, `LineupWithdrawalService`, `ExpressReminderService`; §3 si cambia alguna regla)
- Vault (`C:\PokeFantasy\vault`, `git pull` antes):
  - `20 Arquitectura/API REST.md`: `POST /v1/leagues` (campos nuevos), `PUT /v1/leagues/{id}/format`, campos nuevos de detalle, "mis ligas" y calendario.
  - `20 Arquitectura/Modelo de datos.md`: `LeagueEntity.format/expressWeekend`, `DraftPick.lockedUntilMatchesPlayed`, `ScheduleEntity.express*ReminderSentFor`.
  - `50 Features/Import automático de replays.md`: job express.
  - `70 Decisiones/ADR-023 Bloqueo y protección en Liga express.md` (plantilla `Plantillas/Plantilla Decisión.md`, `estado: aceptada`, `area: back`): bloqueo por partidos jugados en vez de por jornada, protección derivada de `Match` (sin copiar a los picks), un revelado protegido por jugador, retirada de alineaciones rotas.
  - `50 Features/Liga express.md`: `prs_back` con el número del PR, enlace al plan, quitar las marcas *(propuesta)* ya validadas.

- [ ] **Step 1:** Actualizar docs.
- [ ] **Step 2: Verify completo** — `./mvnw -B -ntp -f src/pom.xml clean verify` con Docker abierto. Expected: `BUILD SUCCESS`, JaCoCo ≥ 80 %, tests de integración ejecutados.
- [ ] **Step 3: Commit, push y PR** — commit `docs: liga express en el backend`; push de `feature/liga-express-back` y PR a `develop` por la API REST de GitHub ("feat: liga express (backend)"), cuerpo con resumen, compatibilidad (front viejo → normal) y pendiente del PR 3 (front). Commit y push del vault a `main`.

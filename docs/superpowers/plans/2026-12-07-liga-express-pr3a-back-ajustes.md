# Liga express PR 3a (ajustes de back) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que `GET /schedule` diga la verdad sobre si se puede declarar en express (con el motivo) y cerrar cuatro minors de la revisión del PR 2, antes del front (PR 3b).

**Architecture:** Las reglas de alineación pasan de "lanzar 409" a "devolver el motivo" (`lineupBlockedReason`) en `LeagueFormatRules`; `requireLineupOpen` queda como método por defecto que lanza ese motivo, así el handler de declarar no cambia y `GetScheduleCommandHandler` usa la misma regla para `lineupOpen`. El resto son validaciones puntuales en sus handlers, un índice y un texto.

**Tech Stack:** Java 21, Spring Boot, MongoTemplate, JUnit 5, Mockito, AssertJ, Testcontainers.

**Spec:** `C:\PokeFantasy\vault\50 Features\Liga express.md` (secciones "Alineación" y "Pendiente") y `C:\PokeFantasy\vault\70 Decisiones\ADR-023 Bloqueo y protección en Liga express.md`. Decisiones del 2026-12-07: hacer este PR de back antes del front, con `lineupOpen=false` + motivo y los minors de `seasonStartDate`, `PUT /format` con draft en curso, índice y texto del motivo de replay.

## Global Constraints

- Rama `feature/liga-express-ajustes` desde `origin/develop` (`41aebb6`, ya con #226). PR contra `develop`.
- Maven con JDK 23: `export JAVA_HOME=/e/jdk-23.0.1` antes de `./mvnw` (el del sistema es 17).
- Campos nuevos opcionales: el front actual (sin `lineupBlockedReason`) sigue funcionando; solo deja de ver el botón cuando declarar daría 409.
- Errores: `IllegalArgumentException` = 400, `IllegalStateException` = 409. Textos en español, sin cambiar los `code`.
- El formato normal (`StandardRules`) no cambia de comportamiento: con su `isLineupOpen` en `true` su motivo siempre está vacío.
- Commits con `git commit -F <fichero>` (UTF-8 sin BOM), terminando en `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `./mvnw -B -ntp -f src/pom.xml clean verify` con Docker abierto antes del push (gate JaCoCo 80 %).

## Review Focus

- Jugador con el rival ya declarado antes del sábado: `lineupOpen=false` y el motivo de "se revelan desde el sábado"; el mismo partido el sábado a las 00:00 vuelve a `lineupOpen=true`.
- Jugador que ya declaró y el rival no: sigue pudiendo cambiar su alineación (`lineupOpen=true`, sin motivo), también antes del sábado.
- Quien no juega el partido o un partido ya revelado: `lineupOpen=false` y sin motivo (no es "bloqueado", es que no le toca).
- Liga express a la que llega `seasonStartDate` igual a la guardada (front viejo que reenvía el formulario): se guarda sin error.
- `PUT /format` con el draft en curso que solo mueve el finde (mismo formato): se permite.

---

### Task 1: Motivo de bloqueo de la alineación en las reglas y en el calendario

**Files:**
- Modify: `src/application/src/main/java/com/villu/pokefantasy/league/format/LeagueFormatRules.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/league/format/StandardRules.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/league/format/ExpressRules.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/schedule/GetScheduleCommandHandler.java`
- Modify: `src/domain/src/main/java/com/villu/pokefantasy/response/ScheduleResponse.java` (`MatchResponse`)
- Test: `src/application/src/test/java/com/villu/pokefantasy/league/format/ExpressRulesTest.java`, `StandardRulesTest.java` (si existe con ese nombre; si no, donde estén hoy los tests de `requireLineupOpen` estándar), `src/application/src/test/java/com/villu/pokefantasy/commands/schedule/GetScheduleCommandHandlerTest.java`

**Interfaces:**
- Produces:
  - `Optional<String> LeagueFormatRules.lineupBlockedReason(ScheduleEntity schedule, Jornada jornada, Match match, LeagueSettings settings, String username)`: motivo por el que `username` no puede declarar ahora su alineación en `match`; vacío si puede.
  - `default void requireLineupOpen(...)` (misma firma que hoy): `lineupBlockedReason(...).ifPresent(r -> { throw new IllegalStateException(r); })`.
  - `ScheduleResponse.MatchResponse.lineupBlockedReason` (`String`, `null` si no hay motivo). Javadoc: "Por qué quien pide no puede declarar ahora aunque el periodo esté abierto (p. ej. en express, revelar antes del sábado); null si puede o si no le toca."

- [ ] **Step 1: Tests de `ExpressRules.lineupBlockedReason`**

Junto a los de `requireLineupOpen` (que siguen igual, porque ahora pasan por el método por defecto). Nuevos:
- `lineupBlockedReason_revelarAntesDelFinde_motivo`: viernes 20:00, rival con alineación, la propia nula → `Optional` con el texto que hoy lanza `requireLineupOpen` ("… ya ha declarado: las alineaciones se revelan desde el sábado a las 00:00, declara la tuya cuando empiece el torneo.").
- `lineupBlockedReason_cambiarLaPropiaAntesDelFinde_vacio`: viernes, propia declarada, rival no → `Optional.empty()`.
- `lineupBlockedReason_otroReveladoProtegido_motivo`: sábado 10:00, otro partido del jugador revelado hace 30 min → "Ya tienes otro partido con las alineaciones reveladas y sin resultado: juégalo antes."
- `lineupBlockedReason_sabado_vacio`: sábado 00:00 exacto, rival declarado → vacío.

- [ ] **Step 2: Ejecutar y ver que no compila / falla**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest=ExpressRulesTest`
Expected: error de compilación, `lineupBlockedReason` no existe.

- [ ] **Step 3: Implementar**

En `LeagueFormatRules`, `lineupBlockedReason` abstracto y `requireLineupOpen` como `default`. En `StandardRules` y `ExpressRules`, el cuerpo actual de `requireLineupOpen` pasa a `lineupBlockedReason` devolviendo `Optional.of(texto)` donde hoy lanza, y se borra su `requireLineupOpen`. Los textos no cambian.

- [ ] **Step 4: Ejecutar los tests de reglas**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest='ExpressRulesTest,StandardRulesTest,DeclareLineupCommandHandlerTest'`
Expected: PASS (los de `requireLineupOpen` y de declarar, sin tocarlos).

- [ ] **Step 5: Tests de `GetScheduleCommandHandler`**

En `GetScheduleCommandHandlerTest` (las reglas son mock: stub de `lineupBlockedReason`):
- `lineupBloqueado_lineupOpenFalseConMotivo`: periodo abierto, jugador del partido sin revelar, `lineupBlockedReason` → `Optional.of("motivo")` ⇒ `lineupOpen == false` y `lineupBlockedReason == "motivo"`.
- `lineupSinMotivo_lineupOpenTrue`: lo mismo con `Optional.empty()` ⇒ `lineupOpen == true`, `lineupBlockedReason == null`.
- `quienNoJuega_sinMotivo`: viewer que no está en el partido ⇒ `lineupBlockedReason == null` y `verify(rules, never()).lineupBlockedReason(...)`.

- [ ] **Step 6: Ver fallar**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest=GetScheduleCommandHandlerTest`
Expected: FAIL / no compila (`lineupBlockedReason` no existe en `MatchResponse`).

- [ ] **Step 7: Implementar**

Campo en `MatchResponse`. En `toMatch`, pasar también `entity`, `jornada` y `settings`; solo si `declarable && periodOpen` se pide `rules.lineupBlockedReason(entity, j, m, settings, viewer)`; con motivo, `lineupOpen(false)` y `lineupBlockedReason(motivo)`; sin él, como hoy.

- [ ] **Step 8: Ejecutar**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest='GetScheduleCommandHandlerTest,ExpressRulesTest'`
Expected: PASS.

- [ ] **Step 9: Commit**

`feat(liga): lineupOpen en express refleja si declarar revelaria antes de tiempo`

---

### Task 2: Ajustes y formato en una liga express

**Files:**
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/league/UpdateLeagueSettingsCommandHandler.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/league/UpdateLeagueFormatCommandHandler.java`
- Test: `UpdateLeagueSettingsCommandHandlerTest.java`, `UpdateLeagueFormatCommandHandlerTest.java` (mismo paquete en `src/test`)

**Interfaces:**
- Consumes: `LeagueEntity.isExpress()`, `DraftRepository.findLatestByLeagueId(String)` (ya lo usa el handler de ajustes).
- Produces: nada nuevo; `UpdateLeagueFormatCommandHandler` recibe `DraftRepository` en su constructor.

- [ ] **Step 1: Tests**

`UpdateLeagueSettingsCommandHandlerTest`:
- `express_seasonStartDateNueva_400`: liga express, guardada `null`, comando con `"2026-12-12"` ⇒ `IllegalArgumentException` con "Una liga express no tiene fecha de inicio: el torneo se juega el fin de semana elegido." y sin `save`.
- `express_mismaSeasonStartDate_guarda`: guardada `"2026-11-07"`, comando con la misma ⇒ guarda y no toca el calendario (`verify(scheduleRepository, never()).save(any())`).

`UpdateLeagueFormatCommandHandlerTest`:
- `cambiarFormato_conDraftEnCurso_409`: STANDARD → EXPRESS, último draft `IN_PROGRESS` ⇒ `IllegalStateException` "No se puede cambiar el formato con el draft en curso." y sin `save`.
- `moverFinde_conDraftEnCurso_permitido`: EXPRESS → EXPRESS con otro sábado y draft `IN_PROGRESS` ⇒ guarda el finde nuevo.

- [ ] **Step 2: Ver fallar**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest='UpdateLeagueSettingsCommandHandlerTest,UpdateLeagueFormatCommandHandlerTest'`
Expected: FAIL en los cuatro nuevos.

- [ ] **Step 3: Implementar**

Ajustes: tras calcular `dateChanged`, `if (league.isExpress() && dateChanged && command.seasonStartDate() != null) throw new IllegalArgumentException(...)`. Formato: tras el 400 de formato nulo y antes del 409 de calendario, si `command.format() != current` y el último draft está `IN_PROGRESS`, `IllegalStateException`.

- [ ] **Step 4: Ejecutar**

Mismo comando. Expected: PASS (los existentes también, ajustando solo el constructor del handler de formato en el test).

- [ ] **Step 5: Commit**

`fix(liga): fecha de inicio y cambio de formato en ligas express`

---

### Task 3: Índice de las ligas express y motivo de replay fuera de plazo

**Files:**
- Modify: `src/domain/src/main/java/com/villu/pokefantasy/repository/entity/LeagueEntity.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/schedule/replay/ReplayCandidates.java:88`
- Test: `src/boot/src/test/java/com/villu/pokefantasy/it/QueriesIntegrationTest.java`, los tests que hoy afirman "Fuera de la semana de la jornada" (buscarlos con `grep -rn "Fuera de la semana" src --include=*Test.java`)

**Interfaces:**
- Consumes: `LeagueRepository.findExpressInPlay(Collection<String> saturdays)`.

- [ ] **Step 1: Tests**

En `QueriesIntegrationTest`:
- `findExpressInPlay_soloExpressDeEsosFindes`: guarda una liga express del `2026-12-12`, otra express del `2026-12-19` y una normal sin formato; `findExpressInPlay(List.of("2026-12-12"))` devuelve solo la primera (comprueba de paso que el enum se guarda y se consulta como `"EXPRESS"`).
- En `declaredIndexesExist_includingUniqueUsername` (o un test hermano), el índice `format_expressWeekend` existe en la colección de ligas.

Cambiar en los tests de candidatos el texto esperado a "Fuera de plazo".

- [ ] **Step 2: Ver fallar**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl boot -am -Dtest='QueriesIntegrationTest,ReplayCandidatesTest' -Dsurefire.failIfNoSpecifiedTests=false` (con Docker; sin él el IT se salta)
Expected: falla el índice y el texto; `findExpressInPlay_soloExpressDeEsosFindes` puede pasar ya (fija el mapeo, no hay que hacerlo fallar).

- [ ] **Step 3: Implementar**

`@CompoundIndex(name = "format_expressWeekend", def = "{'format': 1, 'expressWeekend': 1}")` en `LeagueEntity` (ya está en `INDEXED_ENTITIES`). Motivo: `"Fuera de plazo"` (sirve para la semana de una jornada normal y para el finde express).

- [ ] **Step 4: Ejecutar**

Mismos comandos. Expected: PASS.

- [ ] **Step 5: Verificación completa, docs y commit**

Run: `./mvnw -B -ntp -f src/pom.xml clean verify` con Docker.
Expected: BUILD SUCCESS, JaCoCo cumple.

Vault (`git pull` antes): `API REST.md` (`lineupBlockedReason`, el 400 de `seasonStartDate` en express y el 409 de `PUT /format`), `Liga express.md` (quitar de "Pendiente" los cuatro minors cerrados y añadir el PR a `prs_back`). Commit: `feat(liga): indice de ligas express y motivo de replay fuera de plazo`.

---

### Task 4: PR

- [ ] Push de la rama y PR contra `develop` con la API REST de GitHub (`$env:GITHUB_PERSONAL_ACCESS_TOKEN`, cuerpo leído con `[IO.File]::ReadAllText`), terminando en `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.

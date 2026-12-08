# Robo respeta el tamaño máximo del equipo — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Robar un Pokémon con el equipo lleno da 409 (como comprar del banquillo) y el front lo explica y deshabilita antes de llegar al back.

**Architecture:** Una sola comprobación `requireRoomInTeam` en `TeamTransferService` (back) que usan compra y robo, con el tope en `LeagueEntity.maxTeamSize()` (mismo valor por defecto que el draft). En el front, un texto puro `teamFullText` en `utils/teams.ts` que los modales de robo y compra usan para deshabilitar el botón, y un contador `TeamSize` que se pone en rojo por encima del máximo.

**Tech Stack:** Back Spring Boot (Java 23, JUnit 5, Mockito, AssertJ). Front React 19 + TS + Vitest/Testing Library.

**Spec:** diseño aprobado en la conversación del 2026-12-07 (sin doc de diseño, por norma del usuario). Resumen: robar con el equipo lleno → 409 "Tu equipo está lleno (N/M). Libera un Pokémon para robar."; la compra conserva su texto; front deshabilita "Robar" (opción y confirmación) y "Comprar" con "Tu equipo está lleno (N/M). Libera un Pokémon para hacer sitio."; contador en rojo si N > M; el back sigue validando.

## Global Constraints

- Back: rama `fix/robo-tamano-equipo` desde `origin/develop`, PR contra `develop`. Front: rama `fix/equipo-lleno` desde `origin/main`, PR contra `main`. Sin cambios de API (no hay `api:spec`/`api:types`).
- Tope por defecto cuando la liga no tiene `maxTeamSize` (null o <= 0): **10** (el del draft, `DraftTurnService.DEFAULT_MAX_TEAM_SIZE`). La compra pasaba a usar 20: queda unificado en 10.
- Mensajes del back: `"Tu equipo está lleno (" + size + "/" + max + "). " + hint`, con hint de compra `"No puedes comprar más Pokémon del banquillo."` y de robo `"Libera un Pokémon para robar."`.
- Texto del front: `Tu equipo está lleno (${size}/${max}). Libera un Pokémon para hacer sitio.`
- En el robo la comprobación va antes de cobrar: un 409 no toca saldos ni guarda nada.
- Front: `import type`, nada de lógica de permisos distinta del back, accesibilidad (botón `disabled` + texto visible), CRLF/LF según el fichero.
- Tests back: `./mvnw -B -ntp -f src/pom.xml test -pl application -am` (con `JAVA_HOME=E:\jdk-23.0.1`). Front: `rtk proxy npx vitest run`, `npm run lint`, `npm run build`.
- Commits con `git commit -F` (UTF-8 sin BOM), terminando en `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- Equipo ya por encima del máximo (11/10, datos viejos): robar y comprar siguen bloqueados, el mensaje dice "(11/10)" y el contador sale en rojo.
- Liga sin `maxTeamSize` (ajustes viejos): el back usa 10 en compra, robo y draft; el front ya usa `?? 10` en Equipos.
- Robo rechazado por equipo lleno: no cobra al ladrón, no paga a la víctima, no guarda draft ni liga, no registra actividad ni manda push.
- Intercambiar con el banquillo (swap) y proponer trades siguen disponibles con el equipo lleno: no cambian el tamaño.
- Modales con saldo insuficiente y equipo lleno a la vez: el botón sigue deshabilitado y se ve el motivo del equipo lleno.

---

### Task 1: Back, `requireRoomInTeam` y robo bloqueado

**Files:**
- Modify: `src/domain/src/main/java/com/villu/pokefantasy/repository/entity/LeagueEntity.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/draft/DraftTurnService.java:23-32`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/team/TeamTransferService.java`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/bench/BuyFromBenchCommandHandler.java:65-73`
- Modify: `src/application/src/main/java/com/villu/pokefantasy/commands/steal/StealPokemonCommandHandler.java`
- Test: `src/application/src/test/java/com/villu/pokefantasy/team/TeamTransferServiceTest.java`
- Test: `src/application/src/test/java/com/villu/pokefantasy/commands/steal/StealPokemonCommandHandlerTest.java`

**Interfaces:**
- Produces: `LeagueEntity.maxTeamSize(): int` (no es getter de propiedad, no se persiste; `DEFAULT_MAX_TEAM_SIZE = 10` pasa a `LeagueEntity`); `TeamTransferService.requireRoomInTeam(Market market, String username, String hint): void` (409 con el mensaje de Global Constraints si `draft.teamSize(username) >= league.maxTeamSize()`).

- [ ] **Step 1: Tests que fallan en `TeamTransferServiceTest`**

```java
@Test
void requireRoomInTeam_conElEquipoLleno_da409ConTamanoYMaximo() {
    // liga con maxTeamSize(2), "ash" con 2 picks en el draft del Market
    assertThatThrownBy(() -> service.requireRoomInTeam(market, "ash", "Libera un Pokémon para robar."))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Tu equipo está lleno (2/2). Libera un Pokémon para robar.");
}

@Test
void requireRoomInTeam_porEncimaDelMaximo_daElTamanoReal() { // 3 picks, max 2 → "(3/2)" }

@Test
void requireRoomInTeam_conHueco_noLanza() { // 1 pick, max 2 → assertThatCode(...).doesNotThrowAnyException() }

@Test
void requireRoomInTeam_sinMaxTeamSize_usa10() { // settings null: 9 picks no lanza, 10 picks lanza "(10/10)" }
```

Construir el `Market` con `new TeamTransferService.Market(draft, league, schedule, rules)` como hacen los tests existentes del fichero.

- [ ] **Step 2: Ejecutar y ver que fallan**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am -Dtest=TeamTransferServiceTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: COMPILATION ERROR (`requireRoomInTeam` no existe).

- [ ] **Step 3: Implementar `LeagueEntity.maxTeamSize()` y `requireRoomInTeam`**

`DraftTurnService.maxTeamSize(league)` pasa a devolver `league != null ? league.maxTeamSize() : LeagueEntity.DEFAULT_MAX_TEAM_SIZE` (se conserva el método y la constante referenciada para no tocar sus usos ni sus tests).

- [ ] **Step 4: Ejecutar y ver que pasan**

Run: el mismo de Step 2. Expected: PASS.

- [ ] **Step 5: Test que falla en `StealPokemonCommandHandlerTest`**

```java
@Test
void steal_conElEquipoLleno_da409YNoCobraNiGuarda() {
    // draft con TARGET de VICTIM + 2 picks de STEALER; liga leagueWithTwoMembers(1000, 500)
    // con LeagueSettings.builder().maxTeamSize(2).priceTierS(300).build(); ventana de robos abierta
    assertThatThrownBy(() -> handler.handle(new StealPokemonCommand(LEAGUE_ID, STEALER, TARGET)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Tu equipo está lleno (2/2). Libera un Pokémon para robar.");
    assertThat(getMember(league, STEALER).getCoinBalance()).isEqualTo(1000);
    assertThat(getMember(league, VICTIM).getCoinBalance()).isEqualTo(500);
    verify(draftRepository, never()).save(any());
    verify(leagueRepository, never()).save(any());
    verify(activityEventRepository, never()).save(any());
}
```

- [ ] **Step 6: Ejecutar y ver que falla**

Run: `... -Dtest=StealPokemonCommandHandlerTest ...`
Expected: FAIL (no lanza: el robo se completa).

- [ ] **Step 7: Llamar a `requireRoomInTeam` en robo y compra**

Robo: `teamTransferService.requireRoomInTeam(market, stealer, "Libera un Pokémon para robar.")` justo después de `requireUnlocked` y antes de calcular la cláusula. Compra: sustituir el bloque de `maxTeamSize` por `requireRoomInTeam(market, username, "No puedes comprar más Pokémon del banquillo.")` en el mismo punto; quitar la variable `settings` solo si queda sin uso (la usa `priceForTier`, así que se queda).

- [ ] **Step 8: Suite del módulo en verde**

Run: `./mvnw -B -ntp -f src/pom.xml test -pl application -am`
Expected: BUILD SUCCESS (incluye `BuyFromBenchCommandHandlerTest`, que comprueba "lleno", y `DraftPickCommandHandlerTest`).

- [ ] **Step 9: Commit**

```
fix(mercado): robar respeta el tamaño máximo del equipo
```

### Task 2: Back, verify completo y PR

- [ ] **Step 1:** `./mvnw -B -ntp -f src/pom.xml clean verify` → BUILD SUCCESS.
- [ ] **Step 2:** push de `fix/robo-tamano-equipo` y PR contra `develop` por API REST (cuerpo: qué cambia, mensaje del 409, default unificado a 10, cómo se probó; termina en la línea de Claude Code).

### Task 3: Front, texto de equipo lleno y modales

**Files:**
- Modify: `src/utils/teams.ts`, Test: `src/utils/teams.test.ts`
- Modify: `src/components/teams/RivalActionModal.tsx`, `StealModal.tsx`, `BenchActionModal.tsx`
- Create tests: `src/components/teams/RivalActionModal.test.tsx`, `StealModal.test.tsx`, `BenchActionModal.test.tsx`
- Modify: `src/pages/teams/TeamsModals.tsx`

**Interfaces:**
- Produces: `teamFullText(size: number, max: number): string | null`; prop opcional `teamFull?: string | null` en los tres modales (ausente o null = como hoy).

- [ ] **Step 1: Tests que fallan**
  - `teams.test.ts`: `teamFullText(9, 10)` → `null`; `teamFullText(10, 10)` → `'Tu equipo está lleno (10/10). Libera un Pokémon para hacer sitio.'`; `teamFullText(11, 10)` → contiene `'(11/10)'`.
  - `RivalActionModal.test.tsx`: con `teamFull` y saldo de sobra, el botón con nombre que contiene "Robar" está `disabled` y se ve el texto de `teamFull`; sin `teamFull`, habilitado.
  - `StealModal.test.tsx`: con `teamFull`, el botón "Robar → …" está `disabled` y se ve el texto; sin él y con saldo, habilitado.
  - `BenchActionModal.test.tsx`: con `teamFull`, "Comprar" `disabled` y texto visible, "Intercambiar" sigue habilitado (con `myPicks` no vacío).
- [ ] **Step 2:** `rtk proxy npx vitest run src/utils/teams.test.ts src/components/teams` → FAIL.
- [ ] **Step 3: Implementar.** En cada modal, `disabled = !canAfford || !!teamFull`; el texto de `teamFull` sustituye al subtexto de precio/saldo del botón (Robar/Comprar) y en `StealModal` va en la caja de saldo en `var(--danger)` en lugar de "Te faltan…" (si faltan monedas y además está lleno, se muestra el de equipo lleno). `title` del botón = `teamFull` cuando aplica. `TeamsModals` calcula `teamFull = teamFullText(myTeam?.picks.length ?? 0, maxTeamSize)` (añadir `maxTeamSize` al destructuring del modelo) y lo pasa a los tres modales.
- [ ] **Step 4:** el mismo comando → PASS.
- [ ] **Step 5: Commit** `fix(equipos): explicar y bloquear robo y compra con el equipo lleno`.

### Task 4: Front, contador en rojo por encima del máximo

**Files:**
- Create: `src/components/teams/TeamSize.tsx`, Test: `src/components/teams/TeamSize.test.tsx`
- Modify: `src/components/teams/OwnTeamPanel.tsx:38-40`, `src/components/teams/RivalTeamsList.tsx:81`, `src/pages/teams/TeamsMobileView.tsx:58`, `src/styles/teams.css` (junto a `.rival-team-size`)

**Interfaces:**
- Produces: `TeamSize({ size, max, suffix?, className? }: { size: number; max: number; suffix?: string; className?: string })` → `<span>` con `{size}/{max}{suffix}`; si `size > max` añade la clase `team-size-over` y `title="Por encima del máximo del equipo"`.

- [ ] **Step 1: Test que falla:** `11/10` tiene clase `team-size-over` y ese `title`; `10/10` no; con `suffix=" Pokémon"` el texto es `10/10 Pokémon`.
- [ ] **Step 2:** `rtk proxy npx vitest run src/components/teams/TeamSize.test.tsx` → FAIL.
- [ ] **Step 3:** crear el componente, `.team-size-over { color: var(--danger); font-weight: 600; }`, y usarlo en los tres sitios conservando su estilo actual (`className="rival-team-size"` en rivales; en `OwnTeamPanel` el estilo inline pasa a una clase o se mantiene en un `span` padre; en móvil, `suffix=" Pokémon"`).
- [ ] **Step 4:** PASS, luego suite completa `rtk proxy npx vitest run`, `npm run lint`, `npm run api:check`, `npm run build` en verde.
- [ ] **Step 5: Commit** `feat(equipos): contador en rojo si el equipo pasa del máximo`.

### Task 5: Front PR, prueba en local y vault

- [ ] **Step 1:** con el back de la rama `fix/robo-tamano-equipo` en local (jar recompilado) y el front de `fix/equipo-lleno`, en la liga "Copa express" (exacfb8 a 11/10): contador en rojo, "Robar" y "Comprar" deshabilitados con el texto; un robo forzado por API da 409 con el mensaje.
- [ ] **Step 2:** push y PR contra `main` (indicar que el back es independiente: sin el fix del back el front solo explica antes).
- [ ] **Step 3:** vault (`git pull` antes): regla en la nota del mercado/robos de `50 Features/` (enlace a ambos PRs) y en `50 Features/Trades avanzados.md` aclarar que robo y compra ya respetan `maxTeamSize` y que el 2-por-1 sigue pendiente; commit directo a `main` y push.

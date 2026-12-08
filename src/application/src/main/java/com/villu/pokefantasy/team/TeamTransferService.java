package com.villu.pokefantasy.team;

import com.villu.pokefantasy.commands.schedule.LineupWithdrawalService;
import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.exception.ForbiddenOperationException;
import com.villu.pokefantasy.league.format.LeagueFormatRules;
import com.villu.pokefantasy.league.format.LeagueFormatRulesResolver;
import com.villu.pokefantasy.repository.DraftRepository;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.entity.ClosedListEntity;
import com.villu.pokefantasy.repository.entity.DraftEntity;
import com.villu.pokefantasy.repository.entity.DraftPick;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Reglas comunes a todo lo que mueve Pokémon entre equipos y banca después del draft (robo, trade,
 * swap, compra y liberación). Los equipos viven solo en {@code draft.picks}: aquí se modifican los
 * picks en memoria y cada handler guarda draft y liga dentro de su transacción.
 * <p>
 * Un Pokémon que entra en un equipo después del draft (robo, trade, compra o swap con la banca) queda bloqueado:
 * no puede cambiar de dueño ni volver a la banca mientras lo digan las reglas del formato de la liga
 * ({@link LeagueFormatRules#lockOnEntry}; en el formato normal, hasta que termine la jornada en la que entró).
 */
@Service
public class TeamTransferService {

    /** {@code round} de los picks comprados en la banca (las rondas del draft empiezan en 1). */
    public static final int BENCH_PURCHASE_ROUND = 0;

    private final DraftRepository draftRepository;
    private final ScheduleRepository scheduleRepository;
    private final LeagueRepository leagueRepository;
    private final LeagueFormatRulesResolver rulesResolver;
    private final LineupWithdrawalService lineupWithdrawal;

    public TeamTransferService(DraftRepository draftRepository, ScheduleRepository scheduleRepository,
                               LeagueRepository leagueRepository, LeagueFormatRulesResolver rulesResolver,
                               LineupWithdrawalService lineupWithdrawal) {
        this.draftRepository = draftRepository;
        this.scheduleRepository = scheduleRepository;
        this.leagueRepository = leagueRepository;
        this.rulesResolver = rulesResolver;
        this.lineupWithdrawal = lineupWithdrawal;
    }

    /**
     * Draft completado, liga y calendario, leídos de BD, con la ventana de {@code operation} ya comprobada, y las
     * reglas del formato de la liga.
     */
    public record Market(DraftEntity draft, LeagueEntity league, ScheduleEntity schedule, LeagueFormatRules rules) {}

    public Market openMarket(String leagueId, TeamOperation operation) {
        DraftEntity draft = draftRepository.findLatestByLeagueId(leagueId)
                .filter(d -> d.getStatus() == DraftStatus.COMPLETED)
                .orElseThrow(() -> new IllegalStateException(operation.draftNotCompletedMessage));
        ScheduleEntity schedule = scheduleRepository.findByLeagueId(leagueId)
                .orElseThrow(() -> new IllegalStateException("Esta liga aún no tiene calendario"));
        LeagueEntity league = leagueRepository.findById(leagueId)
                .orElseThrow(() -> new IllegalArgumentException("Liga no encontrada"));

        LeagueFormatRules rules = rulesResolver.forLeague(league);
        if (!rules.isMarketOpen(schedule, league.getSettings(), operation.window)) {
            throw new IllegalStateException(operation.windowClosedMessage);
        }
        return new Market(draft, league, schedule, rules);
    }

    /** Miembro de la liga que hace la operación; 403 si no lo es. */
    public LeagueMember requireMember(LeagueEntity league, String username) {
        return league.getMembers().stream()
                .filter(m -> username.equals(m.getUsername()))
                .findFirst()
                .orElseThrow(() -> new ForbiddenOperationException(
                        "No eres miembro de esta liga"));
    }

    /** Según las reglas del formato de {@code league}; sin calendario nada está bloqueado. */
    public boolean isLocked(DraftPick pick, LeagueEntity league, ScheduleEntity schedule) {
        return schedule != null && rulesResolver.forLeague(league).isLocked(pick, schedule);
    }

    /** 409 si {@code pick} sigue bloqueado (ver {@link #isLocked}). */
    public void requireUnlocked(DraftPick pick, LeagueEntity league, ScheduleEntity schedule) {
        if (isLocked(pick, league, schedule)) {
            throw new IllegalStateException(rulesResolver.forLeague(league).lockedMessage(pick, schedule));
        }
    }

    /** Cobra {@code amount} monedas, o 409 si no le llegan. */
    public void charge(LeagueMember member, int amount) {
        if (member.getCoinBalance() < amount) {
            throw new IllegalStateException(
                    "No tienes suficientes monedas. Necesitas " + amount +
                    " pero tienes " + member.getCoinBalance() + ".");
        }
        member.setCoinBalance(member.getCoinBalance() - amount);
    }

    /**
     * 409 si el equipo de {@code username} ya tiene {@link LeagueEntity#maxTeamSize()} Pokémon o más (compra, robo).
     * {@code hint} dice qué hacer, tras "Tu equipo está lleno (N/M).".
     */
    public void requireRoomInTeam(Market market, String username, String hint) {
        long size = market.draft().teamSize(username);
        int max = market.league().maxTeamSize();
        if (size >= max) {
            throw new IllegalStateException("Tu equipo está lleno (" + size + "/" + max + "). " + hint);
        }
    }

    public void requireOnBench(DraftEntity draft, String pokemonName) {
        if (draft.ownedPokemonNames().contains(pokemonName.toLowerCase())) {
            throw new IllegalStateException("'" + pokemonName + "' no está en el banquillo");
        }
    }

    /**
     * Cambia de dueño un pick (robo, trade) y lo bloquea según las reglas del mercado. Conserva el precio de robo
     * personalizado, que hereda el nuevo dueño.
     */
    public void transfer(Market market, DraftPick pick, String newOwner, Instant now) {
        withdrawLineups(market, pick);
        pick.setUsername(newOwner);
        market.rules().lockOnEntry(pick, market.schedule());
        pick.setPickedAt(now);
    }

    /** Pokémon de la banca al equipo de {@code username} (compra), bloqueado según las reglas del mercado. */
    public DraftPick addFromBench(Market market, String username, ClosedListEntity entry, Instant now) {
        DraftPick pick = new DraftPick(username, entry.getPokemonName(), entry.getPokemonId(),
                BENCH_PURCHASE_ROUND, now, null, null);
        market.rules().lockOnEntry(pick, market.schedule());
        market.draft().getPicks().add(pick);
        return pick;
    }

    /**
     * Sustituye {@code given} por un Pokémon de la banca en la misma posición del equipo (swap). El que entra
     * queda bloqueado según las reglas del mercado.
     */
    public void replaceWithBench(Market market, DraftPick given, ClosedListEntity entry) {
        DraftEntity draft = market.draft();
        int index = draft.getPicks().indexOf(given);
        DraftPick pick = new DraftPick(given.getUsername(), entry.getPokemonName(),
                entry.getPokemonId(), given.getRound(), given.getPickedAt(), null, null);
        market.rules().lockOnEntry(pick, market.schedule());
        draft.getPicks().set(index, pick);
        withdrawLineups(market, given);
    }

    /** El Pokémon vuelve a la banca (liberación). */
    public void releaseToBench(Market market, DraftPick pick) {
        market.draft().getPicks().remove(pick);
        withdrawLineups(market, pick);
    }

    /** {@code pick} deja el equipo de su dueño actual: sus alineaciones sin revelar que lo llevan se retiran. */
    private void withdrawLineups(Market market, DraftPick pick) {
        lineupWithdrawal.withdrawContaining(market.schedule(), market.league().getId(), pick.getUsername(),
                pick.getPokemonName());
    }
}

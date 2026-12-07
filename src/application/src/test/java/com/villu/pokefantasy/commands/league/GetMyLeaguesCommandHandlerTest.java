package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueStatus;
import com.villu.pokefantasy.league.CurrentDraftService;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.response.LeagueResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetMyLeaguesCommandHandlerTest {

    @Mock private LeagueRepository leagueRepository;
    @Mock private CurrentDraftService currentDraftService;

    private GetMyLeaguesCommandHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GetMyLeaguesCommandHandler(leagueRepository, currentDraftService);
    }

    @Test
    void handle_noLeagues_returnsEmptyList() {
        when(leagueRepository.findByMemberUsername("ash")).thenReturn(List.of());
        assertThat(handler.handle(new GetMyLeaguesCommand("ash"))).isEmpty();
    }

    @Test
    void handle_withLeagues_mapsCorrectly() {
        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setName("Kanto");
        league.setCreatedBy("ash");
        league.setStatus(LeagueStatus.ACTIVE);
        league.setMembers(new ArrayList<>(List.of(
                new LeagueMember("ash", com.villu.pokefantasy.dto.LeagueRole.ADMIN, 0),
                new LeagueMember("brock", com.villu.pokefantasy.dto.LeagueRole.USER, 0)
        )));
        when(leagueRepository.findByMemberUsername("ash")).thenReturn(List.of(league));
        when(currentDraftService.statusByLeague(List.of("l1"))).thenReturn(Map.of("l1", DraftStatus.COMPLETED));

        List<LeagueResponse> result = handler.handle(new GetMyLeaguesCommand("ash"));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo("l1");
        assertThat(result.get(0).getName()).isEqualTo("Kanto");
        assertThat(result.get(0).getMemberCount()).isEqualTo(2);
        assertThat(result.get(0).getStatus()).isEqualTo(LeagueStatus.ACTIVE);
        assertThat(result.get(0).getDraftStatus()).isEqualTo(DraftStatus.COMPLETED);
        assertThat(result.get(0).getFormat()).isEqualTo(com.villu.pokefantasy.dto.LeagueFormat.STANDARD);
        assertThat(result.get(0).getExpressWeekend()).isNull();
    }

    @Test
    void handle_ligaExpress_formatoYFinde() {
        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        when(leagueRepository.findByMemberUsername("ash")).thenReturn(List.of(league));

        LeagueResponse result = handler.handle(new GetMyLeaguesCommand("ash")).getFirst();

        assertThat(result.getFormat()).isEqualTo(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        assertThat(result.getExpressWeekend()).isEqualTo("2026-12-12");
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(GetMyLeaguesCommand.class);
    }
}

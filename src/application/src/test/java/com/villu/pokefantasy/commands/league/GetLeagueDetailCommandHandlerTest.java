package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.DraftStatus;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.LeagueStatus;
import com.villu.pokefantasy.league.CurrentDraftService;
import com.villu.pokefantasy.league.LeagueMembershipGuard;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.UserRepository;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import com.villu.pokefantasy.repository.entity.LeagueMember;
import com.villu.pokefantasy.repository.entity.UserEntity;
import com.villu.pokefantasy.response.LeagueDetailResponse;
import com.villu.pokefantasy.response.LeagueMemberResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetLeagueDetailCommandHandlerTest {

    @Mock private LeagueRepository leagueRepository;
    @Mock private LeagueMembershipGuard leagueMembershipGuard;
    @Mock private CurrentDraftService currentDraftService;
    @Mock private UserRepository userRepository;

    private GetLeagueDetailCommandHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GetLeagueDetailCommandHandler(
                leagueRepository, leagueMembershipGuard, currentDraftService, userRepository);
    }

    @Test
    void handle_leagueNotFound_throwsIllegalArgument() {
        when(leagueRepository.findById("l1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> handler.handle(new GetLeagueDetailCommand("l1", "ash")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Liga no encontrada");
    }

    @Test
    void handle_validLeague_mapsCorrectly() {
        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setName("Kanto");
        league.setCreatedBy("ash");
        league.setStatus(LeagueStatus.ACTIVE);
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.ADMIN, 0),
                new LeagueMember("brock", LeagueRole.USER, 0)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        when(currentDraftService.statusOf("l1")).thenReturn(Optional.of(DraftStatus.IN_PROGRESS));

        LeagueDetailResponse result = handler.handle(new GetLeagueDetailCommand("l1", "ash"));

        assertThat(result.getId()).isEqualTo("l1");
        assertThat(result.getName()).isEqualTo("Kanto");
        assertThat(result.getCreatedBy()).isEqualTo("ash");
        assertThat(result.getStatus()).isEqualTo(LeagueStatus.ACTIVE);
        assertThat(result.getDraftStatus()).isEqualTo(DraftStatus.IN_PROGRESS);
        assertThat(result.getMembers()).hasSize(2);
        assertThat(result.getMembers().get(0).getUsername()).isEqualTo("ash");
        assertThat(result.getMembers().get(0).getLeagueRole()).isEqualTo(LeagueRole.ADMIN);
        assertThat(result.getFormat()).isEqualTo(com.villu.pokefantasy.dto.LeagueFormat.STANDARD);
        assertThat(result.getExpressWeekend()).isNull();
    }

    @Test
    void handle_ligaExpress_formatoYFinde() {
        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setFormat(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        league.setExpressWeekend("2026-12-12");
        league.setMembers(List.of(new LeagueMember("ash", LeagueRole.ADMIN, 0)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));

        LeagueDetailResponse result = handler.handle(new GetLeagueDetailCommand("l1", "ash"));

        assertThat(result.getFormat()).isEqualTo(com.villu.pokefantasy.dto.LeagueFormat.EXPRESS);
        assertThat(result.getExpressWeekend()).isEqualTo("2026-12-12");
    }

    @Test
    void handle_includesEachMembersAvatarVersion() {
        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.ADMIN, 0),
                new LeagueMember("brock", LeagueRole.USER, 0)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        UserEntity ash = new UserEntity();
        ash.setName("ash");
        ash.setAvatarVersion(1700000000000L);
        UserEntity brock = new UserEntity();
        brock.setName("brock");
        when(userRepository.findByUsernames(List.of("ash", "brock"))).thenReturn(List.of(ash, brock));

        LeagueDetailResponse result = handler.handle(new GetLeagueDetailCommand("l1", "ash"));

        assertThat(result.getMembers()).extracting(LeagueMemberResponse::getAvatarVersion)
                .containsExactly(1700000000000L, null);
    }

    @Test
    void handle_includesEachMembersShowdownName() {
        LeagueEntity league = new LeagueEntity();
        league.setId("l1");
        league.setMembers(List.of(
                new LeagueMember("ash", LeagueRole.ADMIN, 0),
                new LeagueMember("brock", LeagueRole.USER, 0)));
        when(leagueRepository.findById("l1")).thenReturn(Optional.of(league));
        UserEntity ash = new UserEntity();
        ash.setName("ash");
        ash.setShowdownName("Ash Ketchum");
        UserEntity brock = new UserEntity();
        brock.setName("brock");
        when(userRepository.findByUsernames(List.of("ash", "brock"))).thenReturn(List.of(ash, brock));

        LeagueDetailResponse result = handler.handle(new GetLeagueDetailCommand("l1", "ash"));

        assertThat(result.getMembers()).extracting(LeagueMemberResponse::getShowdownName)
                .containsExactly("Ash Ketchum", null);
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(GetLeagueDetailCommand.class);
    }
}

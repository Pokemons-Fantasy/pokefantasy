package com.villu.pokefantasy.commands.league;

import com.villu.pokefantasy.dto.LeagueFormat;
import com.villu.pokefantasy.dto.LeagueRole;
import com.villu.pokefantasy.dto.LeagueStatus;
import com.villu.pokefantasy.repository.LeagueRepository;
import com.villu.pokefantasy.repository.entity.LeagueEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

import static com.villu.pokefantasy.commands.schedule.JornadaWindowService.LEAGUE_ZONE;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateLeagueCommandHandlerTest {

    @Mock private LeagueRepository leagueRepository;

    private CreateLeagueCommandHandler handler;

    @BeforeEach
    void setUp() {
        handler = new CreateLeagueCommandHandler(leagueRepository);
    }

    private static String nextSaturday() {
        return LocalDate.now(LEAGUE_ZONE).with(TemporalAdjusters.next(DayOfWeek.SATURDAY)).toString();
    }

    private LeagueEntity saved() {
        ArgumentCaptor<LeagueEntity> captor = ArgumentCaptor.forClass(LeagueEntity.class);
        verify(leagueRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void crearExpress_guardaFormatoYFinde() {
        when(leagueRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        String saturday = nextSaturday();

        handler.handle(new CreateLeagueCommand("Torneo", "ash", LeagueFormat.EXPRESS, saturday));

        LeagueEntity league = saved();
        assertThat(league.getFormat()).isEqualTo(LeagueFormat.EXPRESS);
        assertThat(league.getExpressWeekend()).isEqualTo(saturday);
    }

    @Test
    void crearExpress_sinFinde_400() {
        assertThatThrownBy(() -> handler.handle(new CreateLeagueCommand("Torneo", "ash", LeagueFormat.EXPRESS, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Elige el sábado del fin de semana del torneo.");
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void crearNormal_ignoraElFinde() {
        when(leagueRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        handler.handle(new CreateLeagueCommand("Liga", "ash", null, nextSaturday()));

        LeagueEntity league = saved();
        assertThat(league.getFormat()).isEqualTo(LeagueFormat.STANDARD);
        assertThat(league.getExpressWeekend()).isNull();
    }

    @Test
    void handle_userAtLeagueLimit_throwsConflict_andDoesNotSave() {
        when(leagueRepository.countByCreatedBy("ash")).thenReturn(10L);

        assertThatThrownBy(() -> handler.handle(new CreateLeagueCommand("Liga", "ash", null, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Has llegado al máximo de 10 ligas creadas.");
        verify(leagueRepository, never()).save(any());
    }

    @Test
    void handle_userBelowLeagueLimit_createsLeague() {
        when(leagueRepository.countByCreatedBy("ash")).thenReturn(9L);
        LeagueEntity saved = new LeagueEntity();
        saved.setId("l1");
        when(leagueRepository.save(any())).thenReturn(saved);

        assertThat(handler.handle(new CreateLeagueCommand("Liga", "ash", null, null))).isEqualTo("l1");
    }

    @Test
    void handle_blankName_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(new CreateLeagueCommand("  ", "ash", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El nombre de la liga debe tener entre 1 y 40 caracteres.");
    }

    @Test
    void handle_nullName_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(new CreateLeagueCommand(null, "ash", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void handle_blankCreator_throwsIllegalArgument() {
        assertThatThrownBy(() -> handler.handle(new CreateLeagueCommand("Liga", "  ", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Falta el usuario que crea la liga");
    }

    @Test
    void handle_validCommand_savesLeagueAndReturnsId() {
        LeagueEntity saved = new LeagueEntity();
        saved.setId("league-abc");
        when(leagueRepository.save(any())).thenReturn(saved);

        String id = handler.handle(new CreateLeagueCommand("Kanto League", "ash", null, null));

        assertThat(id).isEqualTo("league-abc");

        ArgumentCaptor<LeagueEntity> captor = ArgumentCaptor.forClass(LeagueEntity.class);
        org.mockito.Mockito.verify(leagueRepository).save(captor.capture());
        LeagueEntity entity = captor.getValue();

        assertThat(entity.getName()).isEqualTo("Kanto League");
        assertThat(entity.getCreatedBy()).isEqualTo("ash");
        assertThat(entity.getStatus()).isEqualTo(LeagueStatus.SETUP);
        assertThat(entity.getMembers()).hasSize(1);
        assertThat(entity.getMembers().get(0).getUsername()).isEqualTo("ash");
        assertThat(entity.getMembers().get(0).getLeagueRole()).isEqualTo(LeagueRole.ADMIN);
    }

    @Test
    void commandType_returnsCorrectClass() {
        assertThat(handler.commandType()).isEqualTo(CreateLeagueCommand.class);
    }

    @Test
    void handle_trimsTheName() {
        LeagueEntity saved = new LeagueEntity();
        saved.setId("l1");
        when(leagueRepository.save(any())).thenReturn(saved);

        handler.handle(new CreateLeagueCommand("  Kanto  ", "ash", null, null));

        ArgumentCaptor<LeagueEntity> captor = ArgumentCaptor.forClass(LeagueEntity.class);
        org.mockito.Mockito.verify(leagueRepository).save(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("Kanto");
    }

    @Test
    void handle_tooLongName_isRejected() {
        assertThatThrownBy(() -> handler.handle(new CreateLeagueCommand("x".repeat(41), "ash", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        org.mockito.Mockito.verify(leagueRepository, org.mockito.Mockito.never()).save(any());
    }
}

package com.villu.pokefantasy.commands.schedule;

import com.villu.pokefantasy.dto.MatchStatus;
import com.villu.pokefantasy.dto.PushMessage;
import com.villu.pokefantasy.repository.PushNotificationPort;
import com.villu.pokefantasy.repository.ScheduleRepository;
import com.villu.pokefantasy.repository.UserRepository;
import com.villu.pokefantasy.repository.entity.ScheduleEntity;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Jornada;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.Match;
import com.villu.pokefantasy.repository.entity.ScheduleEntity.MatchLineup;
import com.villu.pokefantasy.repository.entity.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class LineupWithdrawalServiceTest {

    private static final String LEAGUE = "league-1";

    @Mock private ScheduleRepository scheduleRepository;
    @Mock private UserRepository userRepository;
    @Mock private PushNotificationPort pushNotificationPort;

    private LineupWithdrawalService service;
    private ScheduleEntity schedule;
    private Match m1;
    private Match m2;

    @BeforeEach
    void setUp() {
        service = new LineupWithdrawalService(scheduleRepository, userRepository, pushNotificationPort);
        m1 = new Match("m1", "ash", "misty", null, MatchStatus.PENDING);
        m2 = new Match("m2", "brock", "ash", null, MatchStatus.PENDING);
        schedule = new ScheduleEntity();
        schedule.setLeagueId(LEAGUE);
        schedule.setJornadas(new ArrayList<>(List.of(
                new Jornada(1, new ArrayList<>(List.of(m1)), null),
                new Jornada(2, new ArrayList<>(List.of(m2)), null))));
        UserEntity ash = new UserEntity();
        ash.setName("ash");
        ash.setFcmTokens(new ArrayList<>(List.of("token-ash")));
        lenient().when(userRepository.findByUsername("ash")).thenReturn(ash);
    }

    private static MatchLineup lineup(String... names) {
        return new MatchLineup(List.of(names), null, List.of(), Instant.now());
    }

    @Test
    void retiraLaAlineacionSinRevelarQueLoContiene() {
        m1.setPlayer1Lineup(lineup("Pikachu", "Lapras"));
        m2.setPlayer2Lineup(lineup("Onix"));

        service.withdrawContaining(schedule, LEAGUE, "ash", "Pikachu");

        assertThat(m1.getPlayer1Lineup()).isNull();
        assertThat(m2.getPlayer2Lineup()).isNotNull();
        verify(scheduleRepository).save(schedule);
        ArgumentCaptor<PushMessage> push = ArgumentCaptor.forClass(PushMessage.class);
        verify(pushNotificationPort).send(eq(List.of("token-ash")), push.capture());
        assertThat(push.getValue().title()).isEqualTo("Alineación anulada");
        assertThat(push.getValue().body()).isEqualTo("Ya no tienes a Pikachu: vuelve a declarar tu alineación.");
    }

    @Test
    void ignoraMayusculas() {
        m2.setPlayer2Lineup(lineup("Pikachu"));

        service.withdrawContaining(schedule, LEAGUE, "ash", "pikachu");

        assertThat(m2.getPlayer2Lineup()).isNull();
        verify(scheduleRepository).save(schedule);
    }

    @Test
    void noTocaAlineacionesReveladas() {
        m1.setPlayer1Lineup(lineup("Pikachu"));
        m1.setPlayer2Lineup(lineup("Starmie"));

        service.withdrawContaining(schedule, LEAGUE, "ash", "Pikachu");

        assertThat(m1.getPlayer1Lineup()).isNotNull();
        verifyNoInteractions(scheduleRepository, pushNotificationPort);
    }

    @Test
    void noTocaPartidosJugados() {
        m1.setPlayer1Lineup(lineup("Pikachu"));
        m1.setStatus(MatchStatus.COMPLETED);

        service.withdrawContaining(schedule, LEAGUE, "ash", "Pikachu");

        assertThat(m1.getPlayer1Lineup()).isNotNull();
        verifyNoInteractions(scheduleRepository, pushNotificationPort);
    }

    @Test
    void sinCambios_noGuardaNiAvisa() {
        m1.setPlayer2Lineup(lineup("Pikachu")); // la de misty: no es de ash

        service.withdrawContaining(schedule, LEAGUE, "ash", "Pikachu");

        assertThat(m1.getPlayer2Lineup()).isNotNull();
        verifyNoInteractions(scheduleRepository, pushNotificationPort);
    }

    @Test
    void sinCalendario_nada() {
        service.withdrawContaining(null, LEAGUE, "ash", "Pikachu");
        verifyNoInteractions(scheduleRepository, pushNotificationPort);
    }

    @Test
    void sinTokens_guardaSinAvisar() {
        UserEntity noTokens = new UserEntity();
        noTokens.setName("ash");
        lenient().when(userRepository.findByUsername("ash")).thenReturn(noTokens);
        m1.setPlayer1Lineup(lineup("Pikachu"));

        service.withdrawContaining(schedule, LEAGUE, "ash", "Pikachu");

        verify(scheduleRepository).save(schedule);
        verify(pushNotificationPort, never()).send(any(), any());
    }
}

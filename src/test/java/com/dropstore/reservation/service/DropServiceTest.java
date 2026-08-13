package com.dropstore.reservation.service;

import com.dropstore.reservation.api.dto.DropResponse;
import com.dropstore.reservation.cache.DropCacheService;
import com.dropstore.reservation.domain.Drop;
import com.dropstore.reservation.domain.DropStatus;
import com.dropstore.reservation.exception.DropNotFoundException;
import com.dropstore.reservation.repository.DropRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("DropService unit tests")
class DropServiceTest {

    @Mock private DropRepository dropRepository;
    @Mock private DropCacheService dropCacheService;

    @InjectMocks
    private DropService dropService;

    private Drop buildDrop(Long id, DropStatus status, int available) {
        return Drop.builder()
                .id(id)
                .name("Drop " + id)
                .description("Description")
                .totalUnits(100)
                .availableUnits(available)
                .unitPrice(new BigDecimal("99.99"))
                .currency("USD")
                .opensAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .closesAt(Instant.now().plus(1, ChronoUnit.DAYS))
                .status(status)
                .version(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    @Nested
    @DisplayName("listDrops")
    class ListDrops {

        @Test
        @DisplayName("should return all drops when no status filter")
        void listDrops_noFilter() {
            when(dropRepository.findAll()).thenReturn(List.of(
                    buildDrop(1L, DropStatus.OPEN, 50),
                    buildDrop(2L, DropStatus.SCHEDULED, 100)
            ));

            List<DropResponse> result = dropService.listDrops(null);

            assertThat(result).hasSize(2);
        }

        @Test
        @DisplayName("should filter by OPEN status")
        void listDrops_filterByOpen() {
            when(dropRepository.findByStatus(DropStatus.OPEN))
                    .thenReturn(List.of(buildDrop(1L, DropStatus.OPEN, 50)));

            List<DropResponse> result = dropService.listDrops(DropStatus.OPEN);

            assertThat(result).hasSize(1);
            assertThat(result.get(0).status()).isEqualTo(DropStatus.OPEN);
        }
    }

    @Nested
    @DisplayName("getDrop")
    class GetDrop {

        @Test
        @DisplayName("should return drop when it exists")
        void getDrop_found() {
            Drop drop = buildDrop(1L, DropStatus.OPEN, 50);
            when(dropRepository.findById(1L)).thenReturn(Optional.of(drop));
            when(dropCacheService.getCachedAvailability(1L)).thenReturn(Optional.empty());

            DropResponse response = dropService.getDrop(1L);

            assertThat(response.id()).isEqualTo(1L);
            assertThat(response.availableUnits()).isEqualTo(50);
        }

        @Test
        @DisplayName("should throw DropNotFoundException when drop does not exist")
        void getDrop_notFound() {
            when(dropRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> dropService.getDrop(99L))
                    .isInstanceOf(DropNotFoundException.class)
                    .hasMessageContaining("99");
        }
    }

    @Nested
    @DisplayName("transitionDropStatuses")
    class TransitionDropStatuses {

        @Test
        @DisplayName("should open scheduled drops whose opensAt has passed")
        void transitionDropStatuses_opensScheduledDrops() {
            Drop scheduledDrop = buildDrop(1L, DropStatus.SCHEDULED, 100);
            when(dropRepository.findScheduledDropsDue(any())).thenReturn(List.of(scheduledDrop));
            when(dropRepository.findOpenDropsPastCloseTime(any())).thenReturn(List.of());
            when(dropRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            dropService.transitionDropStatuses();

            assertThat(scheduledDrop.getStatus()).isEqualTo(DropStatus.OPEN);
            verify(dropCacheService).cacheAvailability(1L, 100);
        }

        @Test
        @DisplayName("should close open drops whose closesAt has passed")
        void transitionDropStatuses_closesOpenDrops() {
            Drop openDrop = buildDrop(2L, DropStatus.OPEN, 30);
            when(dropRepository.findScheduledDropsDue(any())).thenReturn(List.of());
            when(dropRepository.findOpenDropsPastCloseTime(any())).thenReturn(List.of(openDrop));
            when(dropRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            dropService.transitionDropStatuses();

            assertThat(openDrop.getStatus()).isEqualTo(DropStatus.CLOSED);
            verify(dropCacheService).evictAvailability(2L);
        }
    }
}

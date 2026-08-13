package com.dropstore.reservation.api;

import com.dropstore.reservation.api.dto.DropResponse;
import com.dropstore.reservation.domain.DropStatus;
import com.dropstore.reservation.service.DropService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for browsing drops.
 */
@RestController
@RequestMapping("/api/v1/drops")
@RequiredArgsConstructor
public class DropController {

    private final DropService dropService;

    /**
     * List all drops, optionally filtered by status.
     *
     * <pre>GET /api/v1/drops?status=OPEN</pre>
     */
    @GetMapping
    public ResponseEntity<List<DropResponse>> listDrops(
            @RequestParam(required = false) DropStatus status) {
        return ResponseEntity.ok(dropService.listDrops(status));
    }

    /**
     * Get details for a single drop including current availability.
     *
     * <pre>GET /api/v1/drops/{dropId}</pre>
     */
    @GetMapping("/{dropId}")
    public ResponseEntity<DropResponse> getDrop(@PathVariable Long dropId) {
        return ResponseEntity.ok(dropService.getDrop(dropId));
    }
}

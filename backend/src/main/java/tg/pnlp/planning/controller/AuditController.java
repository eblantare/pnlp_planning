package tg.pnlp.planning.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import tg.pnlp.planning.dto.AuditLogDTO;
import tg.pnlp.planning.dto.AuditSearchResultDTO;
import tg.pnlp.planning.entity.AuditLog;
import tg.pnlp.planning.service.AuditService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/audit-logs")
@RequiredArgsConstructor
@Tag(name = "Audit", description = "Consultation du journal d'audit")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'VALIDATEUR_NIVEAU_1', 'VALIDATEUR_NIVEAU_2', 'VALIDATEUR_NIVEAU_3')")
public class AuditController {

    private final AuditService auditService;

    @GetMapping
    @Operation(summary = "Rechercher dans le journal d'audit (paginé + filtres)")
    public ResponseEntity<AuditSearchResultDTO> search(
            @RequestParam(required = false) UUID utilisateurId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entite,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateDebut,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateFin,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        AuditLog.Action actionEnum = parseAction(action);
        AuditLog.Entite entiteEnum = parseEntite(entite);

        return ResponseEntity.ok(auditService.search(
                utilisateurId, actionEnum, entiteEnum,
                dateDebut, dateFin, search, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Détail d'un log d'audit")
    public ResponseEntity<AuditLogDTO> getById(@PathVariable Long id) {
        return ResponseEntity.ok(auditService.getById(id));
    }

    @GetMapping("/actions")
    @Operation(summary = "Liste des actions distinctes utilisées")
    public ResponseEntity<List<String>> getActions() {
        return ResponseEntity.ok(auditService.getActionsDisponibles());
    }

    @GetMapping("/entites")
    @Operation(summary = "Liste des entités distinctes utilisées")
    public ResponseEntity<List<String>> getEntites() {
        return ResponseEntity.ok(auditService.getEntitesDisponibles());
    }

    private AuditLog.Action parseAction(String s) {
        if (s == null || s.isBlank()) return null;
        try { return AuditLog.Action.valueOf(s.toUpperCase()); }
        catch (IllegalArgumentException e) { return null; }
    }

    private AuditLog.Entite parseEntite(String s) {
        if (s == null || s.isBlank()) return null;
        try { return AuditLog.Entite.valueOf(s.toUpperCase()); }
        catch (IllegalArgumentException e) { return null; }
    }
}

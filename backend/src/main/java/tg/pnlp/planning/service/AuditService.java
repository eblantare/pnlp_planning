package tg.pnlp.planning.service;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tg.pnlp.planning.dto.AuditLogDTO;
import tg.pnlp.planning.dto.AuditSearchResultDTO;
import tg.pnlp.planning.entity.AuditLog;
import tg.pnlp.planning.repository.AuditLogRepository;
import tg.pnlp.planning.repository.UtilisateurRepository;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final UtilisateurRepository utilisateurRepository;

    // ============================================================
    // MÉTHODE PRINCIPALE (utilise SecurityContextHolder)
    // ============================================================

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(AuditLog.Action action,
                    AuditLog.Entite entite,
                    String entiteId,
                    String entiteLibelle,
                    Map<String, Object> details) {
        try {
            AuditLog.AuditLogBuilder builder = AuditLog.builder()
                    .action(action)
                    .entite(entite)
                    .entiteId(entiteId)
                    .entiteLibelle(entiteLibelle)
                    .details(details != null ? details : new HashMap<>())
                    .dateAction(LocalDateTime.now());

            // Contexte utilisateur depuis Spring Security
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated()
                    && !"anonymousUser".equals(auth.getPrincipal())) {
                String username = auth.getName();
                builder.utilisateurUsername(username);
                utilisateurRepository.findByUsername(username).ifPresent(u -> {
                    builder.utilisateurId(u.getId());
                    builder.utilisateurNomComplet(
                            u.getAgent() != null ? u.getAgent().getNomComplet() : u.getUsername());
                });
            }

            enrichirContexteHttp(builder);
            auditLogRepository.save(builder.build());
        } catch (Exception e) {
            log.error("❌ Échec écriture audit log (action={}, entite={}): {}",
                    action, entite, e.getMessage());
        }
    }

    public void log(AuditLog.Action action, AuditLog.Entite entite,
                    String entiteId, String entiteLibelle) {
        log(action, entite, entiteId, entiteLibelle, null);
    }

    // ============================================================
    // MÉTHODE AVEC CONTEXTE UTILISATEUR EXPLICITE
    // (pour login/logout/reset password où le SecurityContext
    //  n'est pas encore/plus établi)
    // ============================================================

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logAvecUtilisateur(AuditLog.Action action,
                                   AuditLog.Entite entite,
                                   UUID utilisateurId,
                                   String username,
                                   String nomComplet,
                                   String entiteId,
                                   String entiteLibelle,
                                   Map<String, Object> details) {
        try {
            AuditLog.AuditLogBuilder builder = AuditLog.builder()
                    .action(action)
                    .entite(entite)
                    .entiteId(entiteId)
                    .entiteLibelle(entiteLibelle)
                    .details(details != null ? details : new HashMap<>())
                    .dateAction(LocalDateTime.now())
                    .utilisateurId(utilisateurId)
                    .utilisateurUsername(username)
                    .utilisateurNomComplet(nomComplet);

            enrichirContexteHttp(builder);
            auditLogRepository.save(builder.build());
        } catch (Exception e) {
            log.error("❌ Échec écriture audit log (action={}, user={}): {}",
                    action, username, e.getMessage());
        }
    }

    // ============================================================
    // Consultation
    // ============================================================

    @Transactional(readOnly = true)
    public AuditSearchResultDTO search(UUID utilisateurId,
                                       AuditLog.Action action,
                                       AuditLog.Entite entite,
                                       LocalDateTime dateDebut,
                                       LocalDateTime dateFin,
                                       String search,
                                       int page,
                                       int size) {
        if (page < 0) page = 0;
        if (size <= 0 || size > 200) size = 25;

        // ✅ CORRECTION : pas de Sort, le ORDER BY est déjà dans la nativeQuery
        PageRequest pageable = PageRequest.of(page, size);

        Page<AuditLog> result = auditLogRepository.search(
                utilisateurId,
                action != null ? action.name() : null,
                entite != null ? entite.name() : null,
                dateDebut, dateFin,
                (search != null && search.isBlank()) ? null : search,
                pageable
        );

        List<AuditLogDTO> content = result.getContent().stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());

        return AuditSearchResultDTO.builder()
                .content(content)
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .currentPage(page)
                .pageSize(size)
                .build();
    }

    @Transactional(readOnly = true)
    public AuditLogDTO getById(Long id) {
        return auditLogRepository.findById(id)
                .map(this::convertToDTO)
                .orElseThrow(() -> new tg.pnlp.planning.exception.ResourceNotFoundException(
                        "Log d'audit non trouvé: " + id));
    }

    public List<String> getActionsDisponibles() {
        return auditLogRepository.findDistinctActions().stream()
                .map(Enum::name).toList();
    }

    public List<String> getEntitesDisponibles() {
        return auditLogRepository.findDistinctEntites().stream()
                .map(Enum::name).toList();
    }

    // ============================================================
    // Purge automatique (24 mois)
    // ============================================================

    @Scheduled(cron = "0 0 3 1 * ?")
    @Transactional
    public void purgerLogsAnciens() {
        LocalDateTime limite = LocalDateTime.now().minusMonths(24);
        try {
            int supprimes = auditLogRepository.deleteOlderThan(limite);
            log.info("🗑️ Purge audit_logs : {} log(s) supprimé(s) (antérieurs au {})",
                    supprimes, limite);
        } catch (Exception e) {
            log.error("❌ Échec purge audit_logs: {}", e.getMessage());
        }
    }

    // ============================================================
    // Helpers
    // ============================================================

    private void enrichirContexteHttp(AuditLog.AuditLogBuilder builder) {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest req = attrs.getRequest();
                builder.ip(extractClientIp(req));
                String ua = req.getHeader("User-Agent");
                if (ua != null && ua.length() > 500) ua = ua.substring(0, 500);
                builder.userAgent(ua);
            }
        } catch (Exception e) {
            log.debug("Contexte HTTP indisponible pour audit: {}", e.getMessage());
        }
    }

    private AuditLogDTO convertToDTO(AuditLog a) {
        return AuditLogDTO.builder()
                .id(a.getId())
                .utilisateurId(a.getUtilisateurId())
                .utilisateurUsername(a.getUtilisateurUsername())
                .utilisateurNomComplet(a.getUtilisateurNomComplet())
                .action(a.getAction() != null ? a.getAction().name() : null)
                .entite(a.getEntite() != null ? a.getEntite().name() : null)
                .entiteId(a.getEntiteId())
                .entiteLibelle(a.getEntiteLibelle())
                .details(a.getDetails())
                .ip(a.getIp())
                .userAgent(a.getUserAgent())
                .dateAction(a.getDateAction())
                .build();
    }

    private String extractClientIp(HttpServletRequest request) {
        String[] headers = {
                "X-Forwarded-For", "X-Real-IP", "Proxy-Client-IP",
                "WL-Proxy-Client-IP", "HTTP_CLIENT_IP", "HTTP_X_FORWARDED_FOR"
        };
        for (String h : headers) {
            String ip = request.getHeader(h);
            if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
                int comma = ip.indexOf(',');
                return comma > 0 ? ip.substring(0, comma).trim() : ip.trim();
            }
        }
        return request.getRemoteAddr();
    }
}
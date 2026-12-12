package tg.pnlp.planning.dto;

import lombok.*;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLogDTO {
    private Long id;
    private UUID utilisateurId;
    private String utilisateurUsername;
    private String utilisateurNomComplet;
    private String action;
    private String entite;
    private String entiteId;
    private String entiteLibelle;
    private Map<String, Object> details;
    private String ip;
    private String userAgent;
    private LocalDateTime dateAction;
}

package tg.pnlp.planning.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "audit_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "utilisateur_id")
    private UUID utilisateurId;

    @Column(name = "utilisateur_username", length = 100)
    private String utilisateurUsername;

    @Column(name = "utilisateur_nom_complet", length = 255)
    private String utilisateurNomComplet;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 50)
    private Action action;

    @Enumerated(EnumType.STRING)
    @Column(name = "entite", nullable = false, length = 50)
    private Entite entite;

    @Column(name = "entite_id", length = 100)
    private String entiteId;

    @Column(name = "entite_libelle", length = 500)
    private String entiteLibelle;

    /** Snapshot JSONB : { "avant": {...}, "apres": {...}, "meta": {...} } */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private Map<String, Object> details;

    @Column(name = "ip", length = 45)
    private String ip;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Column(name = "date_action", nullable = false)
    @Builder.Default
    private LocalDateTime dateAction = LocalDateTime.now();

    // ============================================================
    // ✅ Enums
    // ============================================================

    public enum Action {
        CREATION,
        MODIFICATION,
        SUPPRESSION,
        CHANGEMENT_STATUT,
        VALIDATION,
        RENVOI,
        ENVOI_EMAIL,
        CONNEXION,
        DECONNEXION,
        RESET_PASSWORD,
        CHANGEMENT_MOT_DE_PASSE,
        IMPORT,
        EXPORT
    }

    public enum Entite {
        ACTIVITE,
        AFFECTATION,
        AGENT,
        UTILISATEUR,
        PROFIL,
        CONFLIT,
        AUTHENTIFICATION,
        DOCUMENT,
        EMAIL,
        SYSTEME
    }
}
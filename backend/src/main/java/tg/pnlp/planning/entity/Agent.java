package tg.pnlp.planning.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.time.LocalDate;

@Entity
@Table(name = "agents")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Agent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String nom;

    @Column(nullable = false, length = 100)
    private String prenom;

    @Column(unique = true, length = 255)
    private String email;

    @Column(length = 20)
    private String telephone;

    @Column(length = 100)
    private String poste;

    @Column(length = 255)
    private String unite;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "direction_id")
    private Direction direction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "district_id")
    private District district;

    @Column(nullable = false)
    @Builder.Default
    private Boolean actif = false;

    // ✅ NOUVEAU : rôle spécial pour les destinataires automatiques
    @Enumerated(EnumType.STRING)
    @Column(name = "role_special", nullable = false, length = 20)
    @Builder.Default
    private RoleSpecial roleSpecial = RoleSpecial.AUCUN;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "agent", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private Set<Affectation> affectations = new HashSet<>();

    @OneToMany(mappedBy = "agent", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private Set<Indisponibilite> indisponibilites = new HashSet<>();

    // Méthodes utilitaires
    public String getNomComplet() {
        return prenom + " " + nom;
    }

    public boolean isDisponible(LocalDate debut, LocalDate fin) {
        return indisponibilites.stream()
                .noneMatch(i -> i.chevauche(debut, fin));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Agent agent = (Agent) o;
        return id != null && Objects.equals(id, agent.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    /**
     * ✅ NOUVEAU : Enum des rôles spéciaux
     * - AUCUN : agent normal
     * - CHEF_UNITE : chef d'unité / service → reçoit automatiquement tous les TDR
     * - COORDONNATEUR : coordonnateur → reçoit automatiquement tous les TDR
     */
    public enum RoleSpecial {
        AUCUN,
        CHEF_UNITE,
        COORDONNATEUR
    }
}
package tg.pnlp.planning.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "archives_documents")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ArchiveDocument {

    public enum TypeDocument {
        TDR,
        ORDRE_MISSION,
        LETTRE_INVITATION
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type_document", nullable = false, length = 50)
    private TypeDocument typeDocument;

    @Column(name = "titre_activite", nullable = false, length = 500)
    private String titreActivite;

    @Column(name = "activite_id")
    private UUID activiteId;

    @Column(name = "nom_fichier", nullable = false, length = 255)
    private String nomFichier;

    @Column(name = "contenu_base64", nullable = false, columnDefinition = "TEXT")
    private String contenuBase64;

    @CreationTimestamp
    @Column(name = "date_archivage", nullable = false, updatable = false)
    private LocalDateTime dateArchivage;
}
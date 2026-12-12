package tg.pnlp.planning.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "pta_documents")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PtaDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "numero_ordre", nullable = false)
    private Integer numeroOrdre;

    @Column(name = "titre", nullable = false, length = 500)
    private String titre;

    @Column(name = "nom_fichier", nullable = false, length = 255)
    private String nomFichier;

    @Column(name = "type_fichier", nullable = false, length = 50)
    private String typeFichier;

    @Column(name = "taille_octets")
    private Long tailleOctets;

    @Column(name = "chemin", nullable = false, length = 500)
    private String chemin;

    @CreationTimestamp
    @Column(name = "date_ajout", nullable = false, updatable = false)
    private LocalDateTime dateAjout;

    @Column(name = "date_document")
    private LocalDate dateDocument;

    @Column(name = "created_by")
    private UUID createdBy;
}
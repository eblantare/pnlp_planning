package tg.pnlp.planning.dto;

import lombok.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PtaDocumentDTO {
    private UUID id;
    private Integer numeroOrdre;
    private String titre;
    private String nomFichier;
    private String typeFichier;
    private Long tailleOctets;
    private LocalDateTime dateAjout;
    private LocalDate dateDocument;
}

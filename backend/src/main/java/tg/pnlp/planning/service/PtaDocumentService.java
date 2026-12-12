package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tg.pnlp.planning.dto.PtaDocumentDTO;
import tg.pnlp.planning.entity.PtaDocument;
import tg.pnlp.planning.exception.BusinessException;
import tg.pnlp.planning.repository.PtaDocumentRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class PtaDocumentService {

    private final PtaDocumentRepository repository;
    private final FileStorageService fileStorageService;

    private static final List<String> EXTENSIONS_AUTORISEES = List.of(
            "pdf", "xlsx", "xls", "csv", "pptx", "ppt"
    );

    @Transactional
    public PtaDocumentDTO importer(MultipartFile file, String titre, LocalDate dateDocument) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Le fichier est obligatoire");
        }

        String originalName = file.getOriginalFilename();
        if (originalName == null) throw new BusinessException("Nom de fichier invalide");

        String extension = originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase();
        if (!EXTENSIONS_AUTORISEES.contains(extension)) {
            throw new BusinessException(
                    "Extension non autorisée. Formats acceptés : " + String.join(", ", EXTENSIONS_AUTORISEES));
        }

        Integer maxNumero = repository.findMaxNumeroOrdre();
        int numeroOrdre = (maxNumero == null ? 0 : maxNumero) + 1;

        String subDir = "pta";
        String path = fileStorageService.store(file, subDir, "PTA_" + numeroOrdre);

        PtaDocument doc = PtaDocument.builder()
                .numeroOrdre(numeroOrdre)
                .titre(titre != null && !titre.isBlank() ? titre : originalName)
                .nomFichier(originalName)
                .typeFichier(extension.toUpperCase())
                .tailleOctets(file.getSize())
                .chemin(path)
                .dateDocument(dateDocument != null ? dateDocument : LocalDate.now())
                .build();

        doc = repository.save(doc);
        log.info("📄 PTA importé : {} ({})", doc.getTitre(), doc.getTypeFichier());

        return convertToDTO(doc);
    }

    public List<PtaDocumentDTO> getDocuments(LocalDate debut, LocalDate fin) {
        List<PtaDocument> docs;
        if (debut != null || fin != null) {
            docs = repository.findByDateRange(debut, fin);
        } else {
            docs = repository.findAllByOrderByNumeroOrdreDesc();
        }
        return docs.stream().map(this::convertToDTO).collect(Collectors.toList());
    }

    @Transactional
    public void supprimer(UUID id) {
        PtaDocument doc = repository.findById(id)
                .orElseThrow(() -> new BusinessException("Document PTA non trouvé: " + id));
        fileStorageService.delete(doc.getChemin());
        repository.deleteById(id);
        log.info("🗑️ PTA supprimé : {}", doc.getTitre());
    }

    public byte[] telecharger(UUID id) {
        PtaDocument doc = repository.findById(id)
                .orElseThrow(() -> new BusinessException("Document PTA non trouvé: " + id));
        return fileStorageService.load(doc.getChemin());
    }

    public String getNomFichier(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new BusinessException("Document PTA non trouvé"))
                .getNomFichier();
    }

    private PtaDocumentDTO convertToDTO(PtaDocument doc) {
        return PtaDocumentDTO.builder()
                .id(doc.getId())
                .numeroOrdre(doc.getNumeroOrdre())
                .titre(doc.getTitre())
                .nomFichier(doc.getNomFichier())
                .typeFichier(doc.getTypeFichier())
                .tailleOctets(doc.getTailleOctets())
                .dateAjout(doc.getDateAjout())
                .dateDocument(doc.getDateDocument())
                .build();
    }
}

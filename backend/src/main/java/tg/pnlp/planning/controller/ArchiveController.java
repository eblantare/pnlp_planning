package tg.pnlp.planning.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tg.pnlp.planning.entity.ArchiveDocument;
import tg.pnlp.planning.repository.ArchiveDocumentRepository;

import java.util.Base64;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/archives")
@RequiredArgsConstructor
public class ArchiveController {

    private final ArchiveDocumentRepository repository;

    @GetMapping
    public ResponseEntity<List<ArchiveDocument>> getArchives(
            @RequestParam(required = false) ArchiveDocument.TypeDocument type) {

        List<ArchiveDocument> archives = (type != null)
                ? repository.findByTypeDocumentOrderByDateArchivageDesc(type)
                : repository.findAllByOrderByDateArchivageDesc();

        // On vide le contenu lourd pour ne pas saturer le réseau
        archives.forEach(a -> a.setContenuBase64(null));

        return ResponseEntity.ok(archives);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable UUID id) {
        ArchiveDocument doc = repository.findById(id).orElseThrow();
        byte[] contenu = Base64.getDecoder().decode(doc.getContenuBase64());

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + doc.getNomFichier() + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(contenu);
    }
}
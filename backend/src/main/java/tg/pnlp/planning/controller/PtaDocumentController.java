package tg.pnlp.planning.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tg.pnlp.planning.dto.PtaDocumentDTO;
import tg.pnlp.planning.service.PtaDocumentService;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/pta")
@RequiredArgsConstructor
public class PtaDocumentController {

    private final PtaDocumentService service;

    @GetMapping
    public ResponseEntity<List<PtaDocumentDTO>> getDocuments(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate debut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fin) {
        return ResponseEntity.ok(service.getDocuments(debut, fin));
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'PLANIFICATEUR')")
    public ResponseEntity<PtaDocumentDTO> importer(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "titre", required = false) String titre,
            @RequestParam(value = "dateDocument", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDocument) {
        return ResponseEntity.ok(service.importer(file, titre, dateDocument));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> telecharger(@PathVariable UUID id) {
        byte[] contenu = service.telecharger(id);
        String nom = service.getNomFichier(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nom + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(contenu);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'PLANIFICATEUR')")
    public ResponseEntity<Void> supprimer(@PathVariable UUID id) {
        service.supprimer(id);
        return ResponseEntity.noContent().build();
    }
}
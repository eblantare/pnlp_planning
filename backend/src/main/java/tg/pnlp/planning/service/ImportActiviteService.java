package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tg.pnlp.planning.dto.ActiviteDTO;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class ImportActiviteService {

    private final PlanningService planningService;

    // ✅ Colonne du titre dans le fichier Excel (0 = A, 1 = B, 2 = C, ..., 4 = E)
    // D'après votre fichier, le titre est en colonne E (index 4).
    private static final int COLONNE_TITRE_EXCEL = 4;

    @Transactional
    public List<ActiviteDTO> importerActivites(MultipartFile file) {
        String filename = file.getOriginalFilename();
        if (filename == null) throw new RuntimeException("Fichier invalide");

        if (filename.toLowerCase().endsWith(".xlsx")) {
            return lireExcel(file);
        } else {
            return lireCsv(file);
        }
    }

    private List<ActiviteDTO> lireExcel(MultipartFile file) {
        List<ActiviteDTO> activitesCreees = new ArrayList<>();
        try (InputStream is = file.getInputStream();
             Workbook workbook = WorkbookFactory.create(is)) {

            Sheet sheet = workbook.getSheetAt(0);
            log.info("📂 [IMPORT] Fichier : {}", file.getOriginalFilename());

            Iterator<Row> rows = sheet.iterator();

            // Sauter l'en-tête
            if (rows.hasNext()) rows.next();

            while (rows.hasNext()) {
                Row row = rows.next();
                int rowNum = row.getRowNum() + 1;

                ActiviteDTO dto = new ActiviteDTO();

                // ✅ On ne lit QUE le titre (colonne E, index 4)
                Cell cellTitre = row.getCell(COLONNE_TITRE_EXCEL);
                if (cellTitre == null || cellTitre.getCellType() == CellType.BLANK) {
                    log.warn("⚠️ [IMPORT] Ligne {} ignorée : titre vide", rowNum);
                    continue;
                }

                dto.setTitre(getCellValue(cellTitre));
                dto.setCommentaires(dto.getTitre()); // Commentaire = Titre par défaut

                // ✅ TOUT LE RESTE EST IGNORÉ (dates, lieu, financement...)
                // Ces informations seront ajoutées manuellement par le planificateur.

                dto.setStatut("BROUILLON");
                dto.setTypeLieu("NON_RESIDENT");
                dto.setAuProgramme(false);

                try {
                    var reponse = planningService.creerActivite(dto);
                    if (reponse.getActivite() != null) {
                        activitesCreees.add(reponse.getActivite());
                        log.info("   ✅ Activité importée : {}", dto.getTitre());
                    }
                } catch (Exception e) {
                    log.error("   ❌ Échec création '{}' : {}", dto.getTitre(), e.getMessage());
                }
            }

            log.info("🏁 [IMPORT] Terminé : {} activité(s) importée(s)", activitesCreees.size());

        } catch (Exception e) {
            log.error("❌ [IMPORT] Erreur globale : {}", e.getMessage(), e);
            throw new RuntimeException("Erreur lors de la lecture du fichier Excel.", e);
        }
        return activitesCreees;
    }

    private List<ActiviteDTO> lireCsv(MultipartFile file) {
        List<ActiviteDTO> activitesCreees = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String ligne;
            boolean estEntete = true;
            while ((ligne = reader.readLine()) != null) {
                if (estEntete) { estEntete = false; continue; }
                if (ligne.trim().isEmpty()) continue;

                String[] colonnes = ligne.split("[;,]");
                if (colonnes.length == 0) continue;

                ActiviteDTO dto = new ActiviteDTO();
                // ✅ On ne garde que la première colonne (le titre)
                dto.setTitre(colonnes[0].trim());
                dto.setCommentaires(dto.getTitre());

                dto.setStatut("BROUILLON");
                dto.setTypeLieu("NON_RESIDENT");
                dto.setAuProgramme(false);

                try {
                    var reponse = planningService.creerActivite(dto);
                    if (reponse.getActivite() != null) {
                        activitesCreees.add(reponse.getActivite());
                    }
                } catch (Exception e) {
                    log.error("❌ Erreur création '{}' : {}", dto.getTitre(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.error("Erreur lecture CSV : {}", e.getMessage(), e);
            throw new RuntimeException("Erreur lors de la lecture du fichier CSV.", e);
        }
        return activitesCreees;
    }

    private String getCellValue(Cell cell) {
        if (cell == null) return "";
        if (cell.getCellType() == CellType.STRING) return cell.getStringCellValue().trim();
        if (cell.getCellType() == CellType.NUMERIC) {
            if (DateUtil.isCellDateFormatted(cell)) {
                return cell.getLocalDateTimeCellValue().toLocalDate().toString();
            }
            return String.valueOf(cell.getNumericCellValue());
        }
        if (cell.getCellType() == CellType.BOOLEAN) return String.valueOf(cell.getBooleanCellValue());
        return "";
    }
}
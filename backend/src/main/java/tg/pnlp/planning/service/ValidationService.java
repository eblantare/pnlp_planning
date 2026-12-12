package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tg.pnlp.planning.dto.*;
import tg.pnlp.planning.entity.*;
import tg.pnlp.planning.exception.BusinessException;
import tg.pnlp.planning.exception.ResourceNotFoundException;
import tg.pnlp.planning.repository.*;
import tg.pnlp.planning.security.ProfilCodeNormalizer;
import java.util.Objects;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ValidationService {

    private final ActiviteRepository activiteRepository;
    private final AffectationRepository affectationRepository;
    private final AgentRepository agentRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AuditService auditService;

    public Integer getNiveauValidation(Set<String> profils) {
        if (profils == null || profils.isEmpty()) return null;
        Set<String> normalises = new HashSet<>();
        for (String p : profils) normalises.add(ProfilCodeNormalizer.normaliser(p));
        if (normalises.contains(ProfilCodeNormalizer.SUPER_ADMIN)) return -1;
        if (normalises.contains(ProfilCodeNormalizer.VALIDATEUR_NIVEAU_3)) return 3;
        if (normalises.contains(ProfilCodeNormalizer.VALIDATEUR_NIVEAU_2)) return 2;
        if (normalises.contains(ProfilCodeNormalizer.VALIDATEUR_NIVEAU_1)) return 1;
        return null;
    }

    public boolean peutValiderNiveau(Set<String> profils, int niveauCible) {
        Integer niveau = getNiveauValidation(profils);
        if (niveau == null) return false;
        if (niveau == -1) return true;
        return niveau == niveauCible;
    }

    public List<ActiviteDTO> listerActivitesAValider(Integer niveau) {
        if (niveau == null) return List.of();
        List<Activite> activites = (niveau == -1)
                ? activiteRepository.findAllEnAttenteValidation()
                : (niveau >= 1 && niveau <= 3 ? activiteRepository.findByStatutEnAttenteAndNiveau(niveau) : List.of());
        return activites.stream().map(this::convertToDTO).toList();
    }

    public long compterActivitesAValider(Integer niveau) {
        if (niveau == null) return 0;
        if (niveau == -1) {
            return activiteRepository.countByStatut(Activite.StatutActivite.EN_ATTENTE_VALIDATION);
        }
        if (niveau < 1 || niveau > 3) return 0;
        return activiteRepository.countByStatutAndNiveauValidationActuel(
                Activite.StatutActivite.EN_ATTENTE_VALIDATION, niveau);
    }

    @Transactional
    public ActiviteDTO traiterConflits(UUID activiteId,
                                       List<ValidationConflitDTO> actions,
                                       Set<String> profils) {
        Activite activite = activiteRepository.findById(activiteId)
                .orElseThrow(() -> new ResourceNotFoundException("Activité non trouvée"));
        verifierDroitValidation(activite, profils);
        if (actions == null || actions.isEmpty()) {
            throw new BusinessException("Aucune action fournie");
        }
        validerMotifsObligatoires(actions);
        appliquerActionsSoumises(activite, actions);
        return convertToDTO(activite);
    }

    @Transactional
    public ActiviteDTO valider(UUID activiteId,
                               DecisionValidationDTO decision,
                               Set<String> profils) {
        Activite activite = activiteRepository.findById(activiteId)
                .orElseThrow(() -> new ResourceNotFoundException("Activité non trouvée"));
        verifierDroitValidation(activite, profils);

        if (activite.getStatut() != Activite.StatutActivite.EN_ATTENTE_VALIDATION) {
            throw new BusinessException("L'activité n'est pas en attente de validation");
        }

        if (decision.getActions() != null && !decision.getActions().isEmpty()) {
            validerMotifsObligatoires(decision.getActions());
            appliquerActionsSoumises(activite, decision.getActions());
        }

        String dec = decision.getDecision() == null ? "" : decision.getDecision().toUpperCase();
        int niveauActuel = activite.getNiveauValidationActuel() != null
                ? activite.getNiveauValidationActuel() : 1;

        // ✅ Ajout du motif dans l'historique avec le nom du validateur
        if (decision.getCommentaire() != null && !decision.getCommentaire().isBlank()) {
            String username = "Validateur N" + niveauActuel;
            try {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth != null) {
                    username = auth.getName();
                }
            } catch (Exception e) {
                // Fallback
            }

            String prefix = "[" + username + " (N" + niveauActuel + ")] ";
            activite.setCommentaires(
                    (activite.getCommentaires() != null ? activite.getCommentaires() + "\n\n" : "")
                            + prefix + decision.getCommentaire()
            );
        }

        switch (dec) {
            case "VALIDER" -> {
                // ✅ NOUVEAU : Seul le niveau 3 (ou Super Admin) peut valider définitivement
                if (niveauActuel < 3) {
                    throw new BusinessException(
                            "Seul le validateur de niveau 3 peut valider définitivement l'activité. " +
                                    "Vous êtes au niveau " + niveauActuel + ". Utilisez 'Renvoyer au niveau supérieur'.");
                }

                verifierTousConflitsTraites(activite);
                appliquerActionsConflits(activite);
                activite.setStatut(Activite.StatutActivite.PLANIFIEE);
                activite.setValideParNiveau(niveauActuel);
                activite.setNiveauValidationActuel(null);
                activiteRepository.save(activite);
                envoyerTdrApresValidation(activite);
                notificationService.notifierValidationFinale(activite);
                log.info("Activité '{}' validée par niveau {}", activite.getTitre(), niveauActuel);
            }
            case "RENVOYER_NIVEAU_SUPERIEUR" -> {
                if (niveauActuel >= 3) {
                    throw new BusinessException(
                            "Le niveau 3 est le dernier niveau. Renvoyez au planificateur ou validez.");
                }
                if (decision.getCommentaire() == null || decision.getCommentaire().isBlank()) {
                    throw new BusinessException("Un motif est requis pour renvoyer au niveau supérieur");
                }
                activite.setNiveauValidationActuel(niveauActuel + 1);
                activite.setMotifRenvoi(
                        "[Renvoi N" + niveauActuel + " vers N" + (niveauActuel + 1) + "] "
                                + decision.getCommentaire()
                );
                activiteRepository.save(activite);
                notificationService.notifierValidateur(activite, niveauActuel + 1);
                log.info("Activité '{}' renvoyée au niveau {} (motif: {})",
                        activite.getTitre(), niveauActuel + 1, decision.getCommentaire());
            }
            case "RENVOYER_PLANIFICATEUR" -> {
                if (decision.getCommentaire() == null || decision.getCommentaire().isBlank()) {
                    throw new BusinessException("Un commentaire est requis pour renvoyer au planificateur");
                }
                activite.setStatut(Activite.StatutActivite.RENVOYE_POUR_CORRECTION);
                activite.setRenvoyeParNiveau(niveauActuel);
                activite.setNiveauValidationActuel(null);
                activiteRepository.save(activite);
                notificationService.notifierPlanificateurRenvoi(activite, decision.getCommentaire());
                log.info("Activité '{}' renvoyée au planificateur par N{}", activite.getTitre(), niveauActuel);
            }
            default -> throw new BusinessException("Décision inconnue: " + decision.getDecision());
        }

        try {
            Map<String, Object> details = new HashMap<>();
            details.put("decision", dec);
            details.put("commentaire", decision.getCommentaire());
            details.put("niveauValidateur", niveauActuel);
            if (decision.getActions() != null) {
                List<Map<String, Object>> actionsSnapshot = decision.getActions().stream()
                        .map(a -> {
                            Map<String, Object> m = new HashMap<>();
                            m.put("affectationId", a.getAffectationId());
                            m.put("action", a.getAction());
                            m.put("agentRemplacantId", a.getAgentRemplacantId());
                            m.put("motif", a.getMotif());
                            return m;
                        })
                        .toList();
                details.put("actions", actionsSnapshot);
            }
            AuditLog.Action actionAudit = switch (dec) {
                case "VALIDER" -> AuditLog.Action.VALIDATION;
                case "RENVOYER_PLANIFICATEUR", "RENVOYER_NIVEAU_SUPERIEUR" -> AuditLog.Action.RENVOI;
                default -> AuditLog.Action.VALIDATION;
            };
            String libelleAudit = switch (dec) {
                case "VALIDER" -> "Validation activité N" + niveauActuel;
                case "RENVOYER_PLANIFICATEUR" -> "Renvoi au planificateur";
                case "RENVOYER_NIVEAU_SUPERIEUR" -> "Renvoi au niveau supérieur";
                default -> "Décision : " + dec;
            };
            auditService.log(actionAudit, AuditLog.Entite.CONFLIT,
                    activite.getId().toString(), libelleAudit, details);
        } catch (Exception e) {
            log.error("Erreur log audit valider(): {}", e.getMessage());
        }
        return convertToDTO(activite);
    }

    private void validerMotifsObligatoires(List<ValidationConflitDTO> actions) {
        if (actions == null) return;
        List<String> manquants = new ArrayList<>();
        for (ValidationConflitDTO a : actions) {
            if (a.getAction() == null) continue;
            String act = a.getAction().toUpperCase();

            if ("RETIRER".equals(act) || "FORCER".equals(act)) {
                // ✅ On vérifie que le motif est présent, sinon erreur
                if (a.getMotif() == null || a.getMotif().isBlank()) {
                    manquants.add(a.getAffectationId() != null ? a.getAffectationId().toString() : "?");
                }
            }
        }
        if (!manquants.isEmpty()) {
            throw new BusinessException(
                    "Un motif est obligatoire pour les actions RETIRER et FORCER. "
                            + "Conflit(s) sans motif : " + String.join(", ", manquants));
        }
    }

    private void appliquerActionsSoumises(Activite activite, List<ValidationConflitDTO> actions) {
        for (ValidationConflitDTO action : actions) {
            if (action.getAction() == null
                    || action.getAction().equalsIgnoreCase("EN_ATTENTE")) {
                continue;
            }
            Affectation aff = affectationRepository.findById(action.getAffectationId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Affectation non trouvée: " + action.getAffectationId()));
            if (!aff.getActivite().getId().equals(activite.getId())) {
                throw new BusinessException("L'affectation n'appartient pas à cette activité");
            }
            if (!Boolean.TRUE.equals(aff.getEnConflit())) {
                throw new BusinessException("Cette affectation n'est pas en conflit");
            }
            switch (action.getAction().toUpperCase()) {
                case "RETIRER" -> {
                    aff.setActionValidation(Affectation.ActionValidation.RETIRER);
                    aff.setForce(false);
                    aff.setAgentRemplacant(null);
                    aff.setMotifConflit(action.getMotif());
                }
                case "FORCER" -> {
                    aff.setActionValidation(Affectation.ActionValidation.FORCER);
                    aff.setForce(true);
                    aff.setAgentRemplacant(null);
                    aff.setMotifConflit(action.getMotif());
                }
                case "REMPLACER" -> {
                    if (action.getAgentRemplacantId() == null) {
                        throw new BusinessException("Un agent remplaçant est requis pour REMPLACER");
                    }
                    Agent remplacant = agentRepository.findById(action.getAgentRemplacantId())
                            .orElseThrow(() -> new ResourceNotFoundException("Agent remplaçant non trouvé"));
                    aff.setActionValidation(Affectation.ActionValidation.REMPLACER);
                    aff.setForce(false);
                    aff.setAgentRemplacant(remplacant);
                    aff.setMotifConflit(action.getMotif());
                }
                default -> throw new BusinessException("Action inconnue: " + action.getAction());
            }
            affectationRepository.save(aff);
        }
        affectationRepository.flush();
    }

    private void envoyerTdrApresValidation(Activite activite) {
        if (Boolean.TRUE.equals(activite.getAuProgramme())) return;
        if (activite.getTdrPath() == null) return;
        if (!Boolean.TRUE.equals(activite.getTdrConforme())) return;
        if (Boolean.TRUE.equals(activite.getTdrEmailEnvoye())) return;
        try {
            List<Agent> agents = affectationRepository.findActivesByActiviteId(activite.getId())
                    .stream().map(Affectation::getAgent).filter(Objects::nonNull).distinct().toList();
            if (agents.isEmpty()) return;
            emailService.envoyerTdrAuxAgents(activite, agents);
            activite.setTdrEmailEnvoye(true);
            activiteRepository.save(activite);
        } catch (Exception e) {
            log.error("❌ Échec envoi TDR après validation: {}", e.getMessage(), e);
        }
    }

    private void verifierDroitValidation(Activite activite, Set<String> profils) {
        Integer niveauValidateur = getNiveauValidation(profils);
        if (niveauValidateur == null) {
            throw new BusinessException("Vous n'avez pas le profil validateur");
        }
        if (niveauValidateur == -1) return;
        Integer niveauActuel = activite.getNiveauValidationActuel();
        if (niveauActuel == null || !niveauActuel.equals(niveauValidateur)) {
            throw new BusinessException(
                    "Vous ne pouvez pas valider cette activité (niveau actuel: " + niveauActuel
                            + ", votre niveau: " + niveauValidateur + ")");
        }
    }

    private void verifierTousConflitsTraites(Activite activite) {
        List<Affectation> conflits = affectationRepository.findByActiviteIdAndEnConflitTrue(activite.getId());
        if (conflits.isEmpty()) return;
        List<Affectation> nonTraites = conflits.stream()
                .filter(a -> a.getActionValidation() == null
                        || a.getActionValidation() == Affectation.ActionValidation.EN_ATTENTE)
                .toList();
        if (!nonTraites.isEmpty()) {
            throw new BusinessException(
                    "Tous les conflits doivent être traités avant de valider. "
                            + nonTraites.size() + " conflit(s) restant(s).");
        }
    }

    private void appliquerActionsConflits(Activite activite) {
        List<Affectation> conflits = affectationRepository.findByActiviteIdAndEnConflitTrue(activite.getId());
        for (Affectation aff : conflits) {
            if (aff.getActionValidation() == null) continue;
            switch (aff.getActionValidation()) {
                case RETIRER -> {
                    affectationRepository.delete(aff);
                    log.info("Agent {} retiré de '{}' (motif: {})",
                            aff.getAgent().getNomComplet(), activite.getTitre(), aff.getMotifConflit());
                }
                case REMPLACER -> {
                    Agent remplacant = aff.getAgentRemplacant();
                    String zone = aff.getZoneAffectation();
                    affectationRepository.delete(aff);
                    if (remplacant != null) {
                        Affectation nouvelle = Affectation.builder()
                                .agent(remplacant).activite(activite).zoneAffectation(zone)
                                .enConflit(false).force(false).build();
                        affectationRepository.save(nouvelle);
                    }
                }
                case FORCER -> {
                    aff.setForce(true);
                    aff.setEnConflit(false);
                    affectationRepository.save(aff);
                    log.info("Conflit forcé pour {} dans '{}' (motif: {})",
                            aff.getAgent().getNomComplet(), activite.getTitre(), aff.getMotifConflit());
                }
                default -> { }
            }
        }
        affectationRepository.flush();
    }

    public ActiviteDTO convertToDTO(Activite activite) {
        List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(activite.getId());
        List<UUID> agentIds = new ArrayList<>();
        List<String> agentNoms = new ArrayList<>();
        List<String> agentZones = new ArrayList<>();
        List<ConflitAgentDTO> conflits = new ArrayList<>();
        for (Affectation aff : affectations) {
            if (aff.getAgent() != null) {
                agentIds.add(aff.getAgent().getId());
                agentNoms.add(aff.getAgent().getNomComplet());
                agentZones.add(aff.getZoneAffectation());
            }
            if (Boolean.TRUE.equals(aff.getEnConflit())) {
                conflits.add(ConflitAgentDTO.builder()
                        .agentId(aff.getAgent().getId())
                        .agentNom(aff.getAgent().getNom())
                        .agentPrenom(aff.getAgent().getPrenom())
                        .agentPoste(aff.getAgent().getPoste())
                        .affectationId(aff.getId())
                        .actionValidation(aff.getActionValidation() != null
                                ? aff.getActionValidation().name() : "EN_ATTENTE")
                        .agentRemplacantId(aff.getAgentRemplacant() != null
                                ? aff.getAgentRemplacant().getId() : null)
                        .agentRemplacantNom(aff.getAgentRemplacant() != null
                                ? aff.getAgentRemplacant().getNomComplet() : null)
                        .force(aff.getForce())
                        .motifConflit(aff.getMotifConflit())
                        .build());
            }
        }
        return ActiviteDTO.builder()
                .id(activite.getId()).titre(activite.getTitre())
                .commentaires(activite.getCommentaires())
                .dateDebut(activite.getDateDebut()).dateFin(activite.getDateFin())
                .nombreJours(activite.getNombreJours()).lieu(activite.getLieu())
                .sourceFinancement(activite.getSourceFinancement())
                .typeLieu(activite.getTypeLieu() != null ? activite.getTypeLieu().name() : null)
                .auProgramme(activite.getAuProgramme())
                .statut(activite.getStatut().name())
                .niveauValidationActuel(activite.getNiveauValidationActuel())
                .valideParNiveau(activite.getValideParNiveau())
                .renvoyeParNiveau(activite.getRenvoyeParNiveau())
                .motifRenvoi(activite.getMotifRenvoi())
                .agentIds(agentIds).agentNoms(agentNoms).agentZonesList(agentZones)
                .conflits(conflits)
                .tdrFilename(activite.getTdrFilename())
                .tdrUploadedAt(activite.getTdrUploadedAt())
                .tdrConforme(activite.getTdrConforme())
                .ordreMissionFilename(activite.getOrdreMissionFilename())
                .ordreMissionUploadedAt(activite.getOrdreMissionUploadedAt())
                .ordreMissionConforme(activite.getOrdreMissionConforme())
                .lettreInvitationFilename(activite.getLettreInvitationFilename())
                .lettreInvitationUploadedAt(activite.getLettreInvitationUploadedAt())
                .lettreInvitationConforme(activite.getLettreInvitationConforme())
                .tdrEmailEnvoye(activite.getTdrEmailEnvoye())
                .ordreMissionEmailEnvoye(activite.getOrdreMissionEmailEnvoye())
                .build();
    }
}
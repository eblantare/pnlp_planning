package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tg.pnlp.planning.audit.Auditable;
import tg.pnlp.planning.dto.*;
import tg.pnlp.planning.entity.*;
import tg.pnlp.planning.exception.BusinessException;
import tg.pnlp.planning.exception.ResourceNotFoundException;
import tg.pnlp.planning.repository.*;
import tg.pnlp.planning.security.ProfilCodeNormalizer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class PlanningService {

    private final ActiviteRepository activiteRepository;
    private final AgentRepository agentRepository;
    private final AffectationRepository affectationRepository;
    private final IndisponibiliteRepository indisponibiliteRepository;
    private final ConflictService conflictService;
    private final FileStorageService fileStorageService;
    private final EmailService emailService;
    private final NotificationService notificationService;
    private final AuditService auditService;

    public static final List<String> SOURCES_FINANCEMENT = List.of(
            "FM(GF)", "PMI", "UNICEF","Malaria Consortium", "RBM", "ALMA", "OMS(WHO)", "GIZ", "AHADI", "Autres"
    );

    private Integer calculerNombreJours(ActiviteDTO dto) {
        if (dto.getDateDebut() == null || dto.getDateFin() == null) {
            return null;
        }
        long jours = java.time.temporal.ChronoUnit.DAYS
                .between(dto.getDateDebut(), dto.getDateFin()) + 1;
        boolean isNonResident = "NON_RESIDENT".equalsIgnoreCase(dto.getTypeLieu());
        boolean isAuProgramme = dto.getAuProgramme() != null && dto.getAuProgramme();
        if (isNonResident && !isAuProgramme) {
            jours = jours + 1;
        }
        return (int) Math.max(0, jours);
    }

    // ============================================================
    // CRÉATION
    // ============================================================

    @Auditable(
            action = AuditLog.Action.CREATION,
            entite = AuditLog.Entite.ACTIVITE,
            libelle = "Création activité",
            libelleSpel = "#result.activite != null ? #result.activite.titre : 'Nouvelle activité'",
            idSpel = "#result.activite != null && #result.activite.id != null ? #result.activite.id.toString() : null"
    )
    @Transactional
    public ReponseCreationActiviteDTO creerActivite(ActiviteDTO dto) {
        boolean estAuProgramme = dto.getAuProgramme() != null && dto.getAuProgramme();
        Activite.StatutActivite statutInitial = Activite.StatutActivite.BROUILLON;

        if (dto.getStatut() != null && !dto.getStatut().isBlank()) {
            try {
                Activite.StatutActivite requested = Activite.StatutActivite.valueOf(dto.getStatut().toUpperCase());
                if (requested != Activite.StatutActivite.BROUILLON) {
                    log.info("Création forcée en BROUILLON (le statut '{}' sera appliqué via changerStatut après upload du TDR)",
                            requested);
                }
            } catch (IllegalArgumentException e) {
                throw new BusinessException("Statut invalide: " + dto.getStatut());
            }
        }

        validerActivite(dto, statutInitial);

        if (dto.getDateDebut() != null && dto.getDateFin() != null
                && dto.getDateFin().isBefore(dto.getDateDebut())) {
            throw new BusinessException("La date de fin doit être après la date de début");
        }

        Activite activite = Activite.builder()
                .titre(dto.getTitre())
                .description(dto.getCommentaires())
                .dateDebut(dto.getDateDebut())
                .dateFin(dto.getDateFin())
                .nombreJours(calculerNombreJours(dto))
                .lieu(dto.getLieu())
                .sourceFinancement(dto.getSourceFinancement())
                .typeLieu(parserTypeLieu(dto.getTypeLieu()))
                .auProgramme(estAuProgramme)
                .commentaires(dto.getCommentaires())
                .statut(statutInitial)
                .build();

        List<UUID> agentIds = new ArrayList<>();
        List<UUID> agentIdsForces = new ArrayList<>();
        Map<UUID, String> agentZones = new HashMap<>();

        if (statutInitial != Activite.StatutActivite.BROUILLON) {
            agentIds = dto.getAgentIds() != null ? dto.getAgentIds() : List.of();
            agentIdsForces = dto.getAgentIdsForces() != null ? dto.getAgentIdsForces() : List.of();
            agentZones = dto.getAgentZones() != null ? dto.getAgentZones() : Map.of();
        }

        if (estAuProgramme && !agentIds.isEmpty()) {
            verifierAgentsPasEnMission(agentIds, activite.getDateDebut(), activite.getDateFin());
        }

        List<ConflitAgentDTO> conflits = new ArrayList<>();
        if (!agentIds.isEmpty() && !estAuProgramme && statutInitial != Activite.StatutActivite.BROUILLON) {
            conflits = detecterConflits(activite, agentIds, agentIdsForces);
        }

        // ✅ CORRECTION : Dès que le planificateur soumet (statut demandé = PLANIFIEE),
        // on force le passage en EN_ATTENTE_VALIDATION, qu'il y ait des conflits ou non.
        if (dto.getStatut() != null && dto.getStatut().equalsIgnoreCase("PLANIFIEE")) {

            activite.setStatut(Activite.StatutActivite.EN_ATTENTE_VALIDATION);
            activite.setNiveauValidationActuel(1);
            activite = activiteRepository.save(activite);

            Set<UUID> agentIdsEnConflit = conflits.stream()
                    .map(ConflitAgentDTO::getAgentId)
                    .collect(java.util.stream.Collectors.toSet());

            if (!agentIds.isEmpty()) {
                for (UUID agentId : agentIds) {
                    Agent agent = agentRepository.findById(agentId).orElseThrow();
                    if (!Boolean.TRUE.equals(agent.getActif())) continue;

                    String zone = agentZones.get(agentId);
                    Affectation aff = Affectation.builder()
                            .agent(agent).activite(activite).zoneAffectation(zone)
                            .enConflit(agentIdsEnConflit.contains(agentId))
                            .actionValidation(agentIdsEnConflit.contains(agentId)
                                    ? Affectation.ActionValidation.EN_ATTENTE : null)
                            .build();
                    affectationRepository.save(aff);
                }
            }

            List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(activite.getId());
            String msg = conflits.isEmpty()
                    ? "Activité soumise à validation (aucun conflit)."
                    : "Activité soumise à validation (conflits détectés).";

            return ReponseCreationActiviteDTO.builder()
                    .succes(true)
                    .activite(convertToDTOWithAffectations(activite, affectations))
                    .conflits(conflits)
                    .message(msg)
                    .build();
        }

        activite = activiteRepository.save(activite);

        if (!agentIds.isEmpty()) {
            creerAffectations(activite, agentIds, agentZones);

            if (!estAuProgramme && activite.getDateDebut() != null && activite.getDateFin() != null) {
                retirerAgentsDesActivitesProgramme(agentIds, activite.getDateDebut(), activite.getDateFin());
            }
        }

        List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(activite.getId());

        return ReponseCreationActiviteDTO.builder()
                .succes(true)
                .activite(convertToDTOWithAffectations(activite, affectations))
                .message("Activité créée avec succès")
                .build();
    }

    private void verifierAgentsPasEnMission(List<UUID> agentIds, LocalDate debut, LocalDate fin) {
        if (agentIds == null || agentIds.isEmpty() || debut == null || fin == null) return;
        List<String> agentsEnMission = new ArrayList<>();
        for (UUID agentId : agentIds) {
            List<Affectation> affectations = affectationRepository
                    .findByAgentIdAndActiviteDateDebutLessThanEqualAndActiviteDateFinGreaterThanEqual(
                            agentId, fin, debut);
            for (Affectation aff : affectations) {
                Activite autreActivite = aff.getActivite();
                if (autreActivite != null
                        && autreActivite.getStatut() == Activite.StatutActivite.EN_COURS
                        && !Boolean.TRUE.equals(autreActivite.getAuProgramme())) {
                    Agent agent = agentRepository.findById(agentId).orElse(null);
                    if (agent != null) {
                        agentsEnMission.add(agent.getNomComplet());
                    }
                    break;
                }
            }
        }
        if (!agentsEnMission.isEmpty()) {
            throw new BusinessException(
                    "Impossible d'affecter ces agents à une activité au programme : ils sont déjà en mission. " +
                            "Agents concernés : " + String.join(", ", agentsEnMission));
        }
    }

    // ============================================================
    // VALIDATION
    // ============================================================

    private void validerActivite(ActiviteDTO dto, Activite.StatutActivite statut) {
        boolean estAuProgramme = dto.getAuProgramme() != null && dto.getAuProgramme();
        if (dto.getTitre() == null || dto.getTitre().isBlank()) {
            throw new BusinessException("Le titre est obligatoire");
        }
        if (statut == Activite.StatutActivite.BROUILLON) {
            return;
        }
        if (dto.getDateDebut() == null) {
            throw new BusinessException("La date de début est obligatoire");
        }
        if (dto.getDateFin() == null) {
            throw new BusinessException("La date de fin est obligatoire");
        }
        if (dto.getAgentIds() == null || dto.getAgentIds().isEmpty()) {
            throw new BusinessException("Au moins un participant est obligatoire");
        }
        if (estAuProgramme) {
            return;
        }
        if (dto.getSourceFinancement() == null || dto.getSourceFinancement().isBlank()) {
            throw new BusinessException("La source de financement est obligatoire pour une activité planifiée");
        }
        if (!SOURCES_FINANCEMENT.contains(dto.getSourceFinancement())) {
            throw new BusinessException(
                    "Source de financement invalide. Valeurs autorisées : " + String.join(", ", SOURCES_FINANCEMENT));
        }
        if (dto.getLieu() == null || dto.getLieu().isBlank()) {
            throw new BusinessException("Le lieu est obligatoire pour une activité planifiée");
        }
    }

    // ============================================================
    // CONFLITS
    // ============================================================

    private List<ConflitAgentDTO> detecterConflits(Activite activite,
                                                   List<UUID> agentIds,
                                                   List<UUID> agentIdsForces) {
        List<ConflitAgentDTO> conflits = new ArrayList<>();
        if (activite.getDateDebut() == null || activite.getDateFin() == null) return conflits;

        List<UUID> agentIdsUniques = agentIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        for (UUID agentId : agentIdsUniques) {
            if (agentIdsForces.contains(agentId)) continue;
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + agentId));

            List<Indisponibilite> indispos = indisponibiliteRepository
                    .findByAgentIdAndDateDebutLessThanEqualAndDateFinGreaterThanEqual(
                            agentId, activite.getDateFin(), activite.getDateDebut());

            for (Indisponibilite ind : indispos) {
                conflits.add(ConflitAgentDTO.builder()
                        .agentId(agent.getId()).agentNom(agent.getNom())
                        .agentPrenom(agent.getPrenom()).agentPoste(agent.getPoste())
                        .typeConflit("INDISPONIBILITE").motif(ind.getMotif())
                        .dateDebut(ind.getDateDebut()).dateFin(ind.getDateFin())
                        .build());
            }

            List<Affectation> affectations = affectationRepository
                    .findByAgentIdAndActiviteDateDebutLessThanEqualAndActiviteDateFinGreaterThanEqual(
                            agentId, activite.getDateFin(), activite.getDateDebut());

            for (Affectation aff : affectations) {
                if (activite.getId() != null && aff.getActivite().getId().equals(activite.getId())) {
                    continue;
                }
                Activite autreActivite = aff.getActivite();
                if (Boolean.TRUE.equals(autreActivite.getAuProgramme())) {
                    continue;
                }
                Activite.StatutActivite statutAutre = autreActivite.getStatut();
                if (statutAutre == Activite.StatutActivite.BROUILLON
                        || statutAutre == Activite.StatutActivite.ANNULEE
                        || statutAutre == Activite.StatutActivite.TERMINEE
                        || statutAutre == Activite.StatutActivite.REPORTEE) {
                    continue;
                }
                conflits.add(ConflitAgentDTO.builder()
                        .agentId(agent.getId()).agentNom(agent.getNom())
                        .agentPrenom(agent.getPrenom()).agentPoste(agent.getPoste())
                        .typeConflit("AFFECTATION_SIMULTANEE")
                        .activiteConflit(autreActivite.getTitre())
                        .dateDebut(autreActivite.getDateDebut())
                        .dateFin(autreActivite.getDateFin())
                        .build());
            }
        }

        Map<String, ConflitAgentDTO> uniques = new LinkedHashMap<>();
        for (ConflitAgentDTO c : conflits) {
            String cle = c.getAgentId() + "|" + c.getTypeConflit() + "|"
                    + (c.getActiviteConflit() != null ? c.getActiviteConflit() : "")
                    + "|" + (c.getMotif() != null ? c.getMotif() : "");
            uniques.putIfAbsent(cle, c);
        }
        return new ArrayList<>(uniques.values());
    }

    private void retirerAgentsDesActivitesProgramme(List<UUID> agentIds,
                                                    LocalDate debut,
                                                    LocalDate fin) {
        if (agentIds.isEmpty() || debut == null || fin == null) return;
        List<Activite> activitesProgrammeEnConflit =
                activiteRepository.findActivitesProgrammeChevauchantesPourAgents(debut, fin, agentIds);

        for (Activite prog : activitesProgrammeEnConflit) {
            affectationRepository.deleteByActiviteIdAndAgentIdIn(prog.getId(), agentIds);
            affectationRepository.flush();
            long restants = affectationRepository.countByActiviteId(prog.getId());
            if (restants == 0) {
                prog.setStatut(Activite.StatutActivite.TERMINEE);
                activiteRepository.save(prog);
                log.info("Activité au programme '{}' passée en TERMINEE (plus aucun agent).", prog.getTitre());
            } else {
                log.info("Activité au programme '{}' : {} agent(s) retiré(s), {} restant(s). Statut inchangé.",
                        prog.getTitre(), agentIds.size(), restants);
            }
        }
    }

    private void reactiverActiviteProgrammeSiBesoin(Activite activite) {
        if (!Boolean.TRUE.equals(activite.getAuProgramme())) return;
        if (activite.getStatut() != Activite.StatutActivite.TERMINEE) return;
        long nbAgents = affectationRepository.countByActiviteId(activite.getId());
        if (nbAgents > 0) {
            activite.setStatut(Activite.StatutActivite.PLANIFIEE);
            activiteRepository.save(activite);
            log.info("Activité au programme '{}' réactivée en PLANIFIEE ({} agent(s) ajouté(s)).",
                    activite.getTitre(), nbAgents);
        }
    }

    public List<AgentDTO> trouverRemplacantsPossibles(LocalDate debut, LocalDate fin) {
        List<Agent> tousAgents = agentRepository.findByActifTrue();
        List<AgentDTO> remplacants = new ArrayList<>();
        for (Agent agent : tousAgents) {
            if (conflictService.estDisponible(agent.getId(), debut, fin, null)) {
                remplacants.add(convertAgentToDTO(agent));
            }
        }
        return remplacants;
    }

    private AgentDTO convertAgentToDTO(Agent agent) {
        return AgentDTO.builder().id(agent.getId()).nom(agent.getNom())
                .prenom(agent.getPrenom()).poste(agent.getPoste())
                .actif(agent.getActif()).build();
    }

    private void creerAffectations(Activite activite, List<UUID> agentIds, Map<UUID, String> agentZones) {
        for (UUID agentId : agentIds) {
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + agentId));
            if (!Boolean.TRUE.equals(agent.getActif())) {
                log.warn("Agent inactif ignoré lors de la création d'affectation: {} {} (id={})",
                        agent.getPrenom(), agent.getNom(), agentId);
                continue;
            }
            String zone = agentZones != null ? agentZones.get(agentId) : null;
            Affectation affectation = Affectation.builder()
                    .agent(agent).activite(activite).zoneAffectation(zone).build();
            affectationRepository.save(affectation);
        }
    }

    // ============================================================
    // MISE À JOUR
    // ============================================================

    @Auditable(
            action = AuditLog.Action.MODIFICATION,
            entite = AuditLog.Entite.ACTIVITE,
            libelle = "Modification activité",
            idSpel = "#id.toString()",
            libelleSpel = "#result.activite != null ? #result.activite.titre : null"
    )
    @Transactional
    public ReponseCreationActiviteDTO updateActivite(UUID id, ActiviteDTO dto) {
        Activite activite = activiteRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Activité non trouvée: " + id));

        Activite.StatutActivite ancienStatut = activite.getStatut();
        Activite.StatutActivite nouveauStatut = ancienStatut;
        boolean estAuProgramme = dto.getAuProgramme() != null && dto.getAuProgramme();

        if (dto.getStatut() != null && !dto.getStatut().isBlank()) {
            try {
                nouveauStatut = Activite.StatutActivite.valueOf(dto.getStatut().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new BusinessException("Statut invalide: " + dto.getStatut());
            }
        }

        if (ancienStatut == Activite.StatutActivite.RENVOYE_POUR_CORRECTION
                && nouveauStatut != Activite.StatutActivite.BROUILLON) {
            nouveauStatut = Activite.StatutActivite.EN_ATTENTE_VALIDATION;
            activite.setNiveauValidationActuel(1);
        }

        validerActivite(dto, nouveauStatut);

        if (dto.getDateDebut() != null && dto.getDateFin() != null
                && dto.getDateFin().isBefore(dto.getDateDebut())) {
            throw new BusinessException("La date de fin doit être après la date de début");
        }

        activite.setDateDebut(dto.getDateDebut());
        activite.setDateFin(dto.getDateFin());

        if (dto.getDateDebut() != null && dto.getDateFin() != null) {
            long jours = java.time.temporal.ChronoUnit.DAYS
                    .between(dto.getDateDebut(), dto.getDateFin()) + 1;
            String typeLieuStr = dto.getTypeLieu();
            boolean isNonResident = "NON_RESIDENT".equalsIgnoreCase(typeLieuStr);
            if (isNonResident && !estAuProgramme) {
                jours = jours + 1;
            }
            activite.setNombreJours((int) Math.max(0, jours));
        } else {
            activite.setNombreJours(null);
        }

        activite.setLieu(dto.getLieu());
        activite.setSourceFinancement(dto.getSourceFinancement());
        activite.setTypeLieu(parserTypeLieu(dto.getTypeLieu()));
        activite.setAuProgramme(estAuProgramme);
        activite.setCommentaires(dto.getCommentaires());
        activite.setStatut(nouveauStatut);

        List<UUID> agentIds = dto.getAgentIds() != null ? dto.getAgentIds() : List.of();
        List<UUID> agentIdsForces = dto.getAgentIdsForces() != null ? dto.getAgentIdsForces() : List.of();
        Map<UUID, String> agentZones = dto.getAgentZones() != null ? dto.getAgentZones() : Map.of();

        if (estAuProgramme && !agentIds.isEmpty()) {
            verifierAgentsPasEnMission(agentIds, activite.getDateDebut(), activite.getDateFin());
        }

        if (nouveauStatut == Activite.StatutActivite.BROUILLON) {
            affectationRepository.deleteByActiviteId(id);
            affectationRepository.flush();
        }

        List<ConflitAgentDTO> conflits = new ArrayList<>();
        if (!agentIds.isEmpty() && !estAuProgramme && nouveauStatut != Activite.StatutActivite.BROUILLON) {
            conflits = detecterConflits(activite, agentIds, agentIdsForces);
        }

        // ✅ CORRECTION : Dès que le planificateur soumet, on force la validation.
        if (dto.getStatut() != null && dto.getStatut().equalsIgnoreCase("PLANIFIEE")) {

            activite.setStatut(Activite.StatutActivite.EN_ATTENTE_VALIDATION);
            activite.setNiveauValidationActuel(1);
            activite = activiteRepository.save(activite);

            affectationRepository.deleteByActiviteId(id);
            affectationRepository.flush();

            Set<UUID> agentIdsEnConflit = conflits.stream()
                    .map(ConflitAgentDTO::getAgentId)
                    .collect(java.util.stream.Collectors.toSet());

            if (!agentIds.isEmpty()) {
                for (UUID agentId : agentIds) {
                    Agent agent = agentRepository.findById(agentId).orElseThrow();
                    if (!Boolean.TRUE.equals(agent.getActif())) continue;
                    String zone = agentZones.get(agentId);
                    Affectation aff = Affectation.builder()
                            .agent(agent).activite(activite).zoneAffectation(zone)
                            .enConflit(agentIdsEnConflit.contains(agentId))
                            .actionValidation(agentIdsEnConflit.contains(agentId)
                                    ? Affectation.ActionValidation.EN_ATTENTE : null)
                            .build();
                    affectationRepository.save(aff);
                }
            }

            List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(activite.getId());
            String msg = conflits.isEmpty()
                    ? "Activité soumise à validation (aucun conflit)."
                    : "Activité soumise à validation (conflits détectés).";

            return ReponseCreationActiviteDTO.builder()
                    .succes(true)
                    .activite(convertToDTOWithAffectations(activite, affectations))
                    .conflits(conflits)
                    .message(msg)
                    .build();
        }

        activite = activiteRepository.save(activite);

        if (nouveauStatut != Activite.StatutActivite.BROUILLON) {
            affectationRepository.deleteByActiviteId(id);
            affectationRepository.flush();
            if (!agentIds.isEmpty()) {
                creerAffectations(activite, agentIds, agentZones);

                if (estAuProgramme) {
                    reactiverActiviteProgrammeSiBesoin(activite);
                }

                if (!estAuProgramme && activite.getDateDebut() != null && activite.getDateFin() != null) {
                    retirerAgentsDesActivitesProgramme(agentIds, activite.getDateDebut(), activite.getDateFin());
                }
            }
        }

        List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(id);
        List<Agent> agents = getAgentsDeLActivite(id);

        if (ancienStatut == Activite.StatutActivite.BROUILLON
                && nouveauStatut == Activite.StatutActivite.PLANIFIEE
                && !estAuProgramme
                && activite.getTdrPath() != null
                && Boolean.TRUE.equals(activite.getTdrConforme())
                && !Boolean.TRUE.equals(activite.getTdrEmailEnvoye())) {
            try {
                emailService.envoyerTdrAuxAgents(activite, agents);
                activite.setTdrEmailEnvoye(true);
                activiteRepository.save(activite);
            } catch (Exception e) {
                log.error("Échec envoi TDR (update) pour '{}': {}", activite.getTitre(), e.getMessage());
            }
        }

        if (ancienStatut == Activite.StatutActivite.PLANIFIEE
                && nouveauStatut == Activite.StatutActivite.EN_COURS
                && !estAuProgramme
                && activite.getOrdreMissionPath() != null
                && Boolean.TRUE.equals(activite.getOrdreMissionConforme())
                && !Boolean.TRUE.equals(activite.getOrdreMissionEmailEnvoye())) {
            try {
                emailService.envoyerOrdreMissionAuxAgents(activite, agents);
                activite.setOrdreMissionEmailEnvoye(true);
                activiteRepository.save(activite);
            } catch (Exception e) {
                log.error("Échec envoi OM (update) pour '{}': {}", activite.getTitre(), e.getMessage());
            }
        }

        return ReponseCreationActiviteDTO.builder()
                .succes(true)
                .activite(convertToDTOWithAffectations(activite, affectations))
                .message("Activité modifiée avec succès")
                .build();
    }

    @Transactional
    public void confirmerSoumission(UUID id) {
        Activite activite = getActiviteOrThrow(id);
        if (activite.getStatut() == Activite.StatutActivite.EN_ATTENTE_VALIDATION) {
            notificationService.notifierValidateur(activite, 1);
            log.info("Soumission confirmée. Notification envoyée au validateur pour l'activité: {}", activite.getTitre());
        }
    }

    // ============================================================
    // UPLOAD FICHIERS
    // ============================================================

    @Auditable(
            action = AuditLog.Action.MODIFICATION,
            entite = AuditLog.Entite.DOCUMENT,
            libelle = "Upload TDR",
            idSpel = "#id.toString()",
            libelleSpel = "#result.titre"
    )
    @Transactional
    public ActiviteDTO uploadTdr(UUID id, MultipartFile file, boolean conforme) {
        Activite activite = getActiviteOrThrow(id);
        fileStorageService.validerTypeFichier(file);

        if (activite.getTdrPath() != null) {
            fileStorageService.delete(activite.getTdrPath());
        }

        String subDir = "activites/" + id;
        String path = fileStorageService.store(file, subDir, "TDR");

        activite.setTdrFilename(file.getOriginalFilename());
        activite.setTdrPath(path);
        activite.setTdrUploadedAt(LocalDateTime.now());
        activite.setTdrConforme(conforme);
        activite.setTdrEmailEnvoye(false);

        activite = activiteRepository.save(activite);

        if (activite.getStatut() == Activite.StatutActivite.PLANIFIEE
                && !Boolean.TRUE.equals(activite.getAuProgramme())
                && conforme) {
            try {
                List<Agent> agents = getAgentsDeLActivite(id);
                if (!agents.isEmpty()) {
                    emailService.envoyerTdrAuxAgents(activite, agents);
                    activite.setTdrEmailEnvoye(true);
                    activiteRepository.save(activite);
                }
            } catch (Exception e) {
                log.error("Échec envoi TDR après upload pour '{}': {}", activite.getTitre(), e.getMessage());
            }
        }

        return convertToDTOWithAffectations(activite,
                affectationRepository.findByActiviteIdWithAgent(id));
    }

    @Auditable(
            action = AuditLog.Action.MODIFICATION,
            entite = AuditLog.Entite.DOCUMENT,
            libelle = "Upload Ordre de Mission",
            idSpel = "#id.toString()",
            libelleSpel = "#result.titre"
    )
    @Transactional
    public ActiviteDTO uploadOrdreMission(UUID id, MultipartFile file, boolean conforme) {
        Activite activite = getActiviteOrThrow(id);
        fileStorageService.validerTypeFichier(file);

        if (activite.getOrdreMissionPath() != null) {
            fileStorageService.delete(activite.getOrdreMissionPath());
        }

        String subDir = "activites/" + id;
        String path = fileStorageService.store(file, subDir, "ORDRE_MISSION");

        activite.setOrdreMissionFilename(file.getOriginalFilename());
        activite.setOrdreMissionPath(path);
        activite.setOrdreMissionUploadedAt(LocalDateTime.now());
        activite.setOrdreMissionConforme(conforme);
        activite.setOrdreMissionEmailEnvoye(false);

        activite = activiteRepository.save(activite);

        try {
            autoPassageEnCours(id);
            activite = getActiviteOrThrow(id);
        } catch (Exception e) {
            log.error("Erreur autoPassageEnCours après upload OM: {}", e.getMessage());
        }

        return convertToDTOWithAffectations(activite,
                affectationRepository.findByActiviteIdWithAgent(id));
    }

    @Auditable(
            action = AuditLog.Action.MODIFICATION,
            entite = AuditLog.Entite.DOCUMENT,
            libelle = "Upload Lettre d'invitation",
            idSpel = "#id.toString()",
            libelleSpel = "#result.titre"
    )
    @Transactional
    public ActiviteDTO uploadLettreInvitation(UUID id, MultipartFile file, boolean conforme) {
        Activite activite = getActiviteOrThrow(id);
        fileStorageService.validerTypeFichier(file);

        if (activite.getLettreInvitationPath() != null) {
            fileStorageService.delete(activite.getLettreInvitationPath());
        }

        String subDir = "activites/" + id;
        String path = fileStorageService.store(file, subDir, "LETTRE");

        activite.setLettreInvitationFilename(file.getOriginalFilename());
        activite.setLettreInvitationPath(path);
        activite.setLettreInvitationUploadedAt(LocalDateTime.now());
        activite.setLettreInvitationConforme(conforme);

        activite = activiteRepository.save(activite);

        if (activite.getStatut() == Activite.StatutActivite.EN_COURS
                && !Boolean.TRUE.equals(activite.getAuProgramme())
                && activite.getOrdreMissionPath() != null
                && Boolean.TRUE.equals(activite.getOrdreMissionConforme())
                && !Boolean.TRUE.equals(activite.getOrdreMissionEmailEnvoye())) {
            try {
                List<Agent> agents = getAgentsDeLActivite(id);
                if (!agents.isEmpty()) {
                    emailService.envoyerOrdreMissionAuxAgents(activite, agents);
                    activite.setOrdreMissionEmailEnvoye(true);
                    activiteRepository.save(activite);
                }
            } catch (Exception e) {
                log.error("Échec envoi OM après upload lettre pour '{}': {}",
                        activite.getTitre(), e.getMessage());
            }
        }

        return convertToDTOWithAffectations(activite,
                affectationRepository.findByActiviteIdWithAgent(id));
    }

    @Transactional
    public void supprimerTdr(UUID id) {
        Activite a = getActiviteOrThrow(id);
        if (a.getTdrPath() != null) fileStorageService.delete(a.getTdrPath());
        a.setTdrFilename(null);
        a.setTdrPath(null);
        a.setTdrUploadedAt(null);
        a.setTdrConforme(false);
        a.setTdrEmailEnvoye(false);
        activiteRepository.save(a);
    }

    @Transactional
    public void supprimerOrdreMission(UUID id) {
        Activite a = getActiviteOrThrow(id);
        if (a.getOrdreMissionPath() != null) fileStorageService.delete(a.getOrdreMissionPath());
        a.setOrdreMissionFilename(null);
        a.setOrdreMissionPath(null);
        a.setOrdreMissionUploadedAt(null);
        a.setOrdreMissionConforme(false);
        a.setOrdreMissionEmailEnvoye(false);
        activiteRepository.save(a);
    }

    @Transactional
    public void supprimerLettreInvitation(UUID id) {
        Activite a = getActiviteOrThrow(id);
        if (a.getLettreInvitationPath() != null) fileStorageService.delete(a.getLettreInvitationPath());
        a.setLettreInvitationFilename(null);
        a.setLettreInvitationPath(null);
        a.setLettreInvitationUploadedAt(null);
        a.setLettreInvitationConforme(false);
        activiteRepository.save(a);
    }

    public byte[] telechargerFichier(UUID id, String type) {
        Activite a = getActiviteOrThrow(id);
        String path = switch (type) {
            case "tdr" -> a.getTdrPath();
            case "ordre_mission" -> a.getOrdreMissionPath();
            case "lettre" -> a.getLettreInvitationPath();
            default -> throw new BusinessException("Type de fichier inconnu: " + type);
        };
        if (path == null) throw new BusinessException("Aucun fichier de ce type attaché à l'activité");
        return fileStorageService.load(path);
    }

    public String getNomFichier(UUID id, String type) {
        Activite a = getActiviteOrThrow(id);
        return switch (type) {
            case "tdr" -> a.getTdrFilename();
            case "ordre_mission" -> a.getOrdreMissionFilename();
            case "lettre" -> a.getLettreInvitationFilename();
            default -> type;
        };
    }

    // ============================================================
    // RENVOI D'EMAILS MANUEL
    // ============================================================

    public void renvoyerTdr(UUID id) {
        Activite activite = getActiviteOrThrow(id);

        if (Boolean.TRUE.equals(activite.getAuProgramme())) {
            throw new BusinessException("Impossible de renvoyer un TDR pour une activité au programme");
        }

        Activite.StatutActivite statut = activite.getStatut();
        if (statut == Activite.StatutActivite.TERMINEE
                || statut == Activite.StatutActivite.ANNULEE
                || statut == Activite.StatutActivite.REPORTEE
                || statut == Activite.StatutActivite.BROUILLON) {
            throw new BusinessException(
                    "Impossible de renvoyer le TDR pour une activité au statut " + statut);
        }

        if (activite.getTdrPath() == null) {
            throw new BusinessException("Aucun TDR attaché à cette activité");
        }

        List<Agent> agents = getAgentsDeLActivite(id);
        emailService.envoyerTdrAuxAgents(activite, agents);
        activite.setTdrEmailEnvoye(true);
        activiteRepository.save(activite);

        try {
            Map<String, Object> details = new HashMap<>();
            details.put("declenchePar", "MANUEL");
            details.put("typeDocument", "TDR");
            details.put("nbAgents", agents.size());

            auditService.log(AuditLog.Action.ENVOI_EMAIL, AuditLog.Entite.EMAIL,
                    activite.getId().toString(),
                    "Renvoi manuel TDR : " + activite.getTitre(),
                    details);
        } catch (Exception e) {
            log.error("Erreur log audit renvoyerTdr(): {}", e.getMessage());
        }
    }

    public void renvoyerOrdreMission(UUID id) {
        Activite activite = getActiviteOrThrow(id);

        if (Boolean.TRUE.equals(activite.getAuProgramme())) {
            throw new BusinessException("Impossible de renvoyer un ordre de mission pour une activité au programme");
        }

        if (activite.getStatut() != Activite.StatutActivite.EN_COURS) {
            throw new BusinessException(
                    "L'ordre de mission ne peut être renvoyé que pour une activité En cours");
        }

        if (activite.getOrdreMissionPath() == null) {
            throw new BusinessException("Aucun ordre de mission attaché à cette activité");
        }

        List<Agent> agents = getAgentsDeLActivite(id);
        emailService.envoyerOrdreMissionAuxAgents(activite, agents);
        activite.setOrdreMissionEmailEnvoye(true);
        activiteRepository.save(activite);

        try {
            Map<String, Object> details = new HashMap<>();
            details.put("declenchePar", "MANUEL");
            details.put("typeDocument", "ORDRE_MISSION");
            details.put("nbAgents", agents.size());

            auditService.log(AuditLog.Action.ENVOI_EMAIL, AuditLog.Entite.EMAIL,
                    activite.getId().toString(),
                    "Renvoi manuel Ordre de Mission : " + activite.getTitre(),
                    details);
        } catch (Exception e) {
            log.error("Erreur log audit renvoyerOrdreMission(): {}", e.getMessage());
        }
    }

    // ============================================================
    // CHANGEMENT DE STATUT
    // ============================================================

    @Auditable(
            action = AuditLog.Action.CHANGEMENT_STATUT,
            entite = AuditLog.Entite.ACTIVITE,
            libelle = "Changement statut activité",
            idSpel = "#id.toString()",
            libelleSpel = "#result.titre + ' → ' + #result.statut"
    )
    @Transactional
    public ActiviteDTO changerStatut(UUID id, String statut) {
        Activite activite = getActiviteOrThrow(id);
        Activite.StatutActivite ancienStatut = activite.getStatut();
        Activite.StatutActivite newStatut;

        try {
            newStatut = Activite.StatutActivite.valueOf(statut.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("Statut invalide: " + statut);
        }

        if (ancienStatut == Activite.StatutActivite.BROUILLON
                && newStatut == Activite.StatutActivite.PLANIFIEE) {
            validerPassageEnPlanifiee(activite);
        }

        if (ancienStatut == Activite.StatutActivite.BROUILLON
                && (newStatut == Activite.StatutActivite.EN_COURS
                || newStatut == Activite.StatutActivite.TERMINEE)) {
            throw new BusinessException(
                    "Une activité en Brouillon doit d'abord être Planifiée avant de changer d'état.");
        }

        // ✅ CORRECTION : On exige l'OM pour passer manuellement en EN_COURS
        if (ancienStatut == Activite.StatutActivite.PLANIFIEE
                && newStatut == Activite.StatutActivite.EN_COURS) {
            validerPassageEnCours(activite);
        }

        if (ancienStatut == Activite.StatutActivite.EN_COURS
                && newStatut == Activite.StatutActivite.TERMINEE) {
            if (activite.getDateFin() != null && LocalDate.now().isBefore(activite.getDateFin())) {
                throw new BusinessException(
                        "Impossible de terminer cette activité : la date de fin ("
                                + activite.getDateFin().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                                + ") n'est pas encore atteinte.");
            }
        }

        if (newStatut == Activite.StatutActivite.BROUILLON
                && ancienStatut != Activite.StatutActivite.BROUILLON) {
            affectationRepository.deleteByActiviteId(id);
            affectationRepository.flush();
        }

        activite.setStatut(newStatut);
        activite = activiteRepository.save(activite);

        List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(id);
        List<Agent> agents = getAgentsDeLActivite(id);

        if (ancienStatut == Activite.StatutActivite.BROUILLON
                && newStatut == Activite.StatutActivite.PLANIFIEE
                && !Boolean.TRUE.equals(activite.getAuProgramme())
                && activite.getTdrPath() != null
                && Boolean.TRUE.equals(activite.getTdrConforme())
                && !Boolean.TRUE.equals(activite.getTdrEmailEnvoye())) {
            try {
                emailService.envoyerTdrAuxAgents(activite, agents);
                activite.setTdrEmailEnvoye(true);
                activiteRepository.save(activite);
            } catch (Exception e) {
                log.error("Échec envoi TDR pour '{}': {}", activite.getTitre(), e.getMessage());
            }
        }

        if (ancienStatut == Activite.StatutActivite.PLANIFIEE
                && newStatut == Activite.StatutActivite.EN_COURS
                && !Boolean.TRUE.equals(activite.getAuProgramme())
                && activite.getOrdreMissionPath() != null
                && Boolean.TRUE.equals(activite.getOrdreMissionConforme())
                && !Boolean.TRUE.equals(activite.getOrdreMissionEmailEnvoye())) {
            try {
                emailService.envoyerOrdreMissionAuxAgents(activite, agents);
                activite.setOrdreMissionEmailEnvoye(true);
                activiteRepository.save(activite);
            } catch (Exception e) {
                log.error("Échec envoi OM pour '{}': {}", activite.getTitre(), e.getMessage());
            }
        }

        if (newStatut == Activite.StatutActivite.BROUILLON
                && ancienStatut != Activite.StatutActivite.BROUILLON) {
            try {
                emailService.notifierChangementStatut(activite, agents, "BROUILLON");
            } catch (Exception e) {
                log.error("Échec notif BROUILLON", e);
            }
        }

        if (newStatut == Activite.StatutActivite.ANNULEE) {
            try {
                emailService.notifierChangementStatut(activite, agents, "ANNULEE");
            } catch (Exception e) {
                log.error("Échec notif ANNULEE", e);
            }
        }

        if (newStatut == Activite.StatutActivite.REPORTEE) {
            try {
                emailService.notifierChangementStatut(activite, agents, "REPORTEE");
            } catch (Exception e) {
                log.error("Échec notif REPORTEE", e);
            }
        }

        return convertToDTOWithAffectations(activite, affectations);
    }

    private void validerPassageEnPlanifiee(Activite activite) {
        List<String> erreurs = new ArrayList<>();

        if (activite.getDateDebut() == null) erreurs.add("la date de début");
        if (activite.getDateFin() == null) erreurs.add("la date de fin");

        List<Affectation> affectations = affectationRepository.findByActiviteIdWithAgent(activite.getId());
        if (affectations.isEmpty()) erreurs.add("au moins un participant");

        boolean estAuProgramme = Boolean.TRUE.equals(activite.getAuProgramme());

        if (!estAuProgramme) {
            if (activite.getLieu() == null || activite.getLieu().isBlank()) erreurs.add("le lieu");
            if (activite.getSourceFinancement() == null || activite.getSourceFinancement().isBlank())
                erreurs.add("la source de financement");

            if (activite.getTdrPath() == null) {
                erreurs.add("le TDR (Termes de Référence)");
            } else if (!Boolean.TRUE.equals(activite.getTdrConforme())) {
                erreurs.add("la confirmation 'conforme à l'original' du TDR");
            }
        }

        if (!erreurs.isEmpty()) {
            throw new BusinessException(
                    "Impossible de planifier : veuillez renseigner " + String.join(", ", erreurs) + ".");
        }
    }

    private void validerPassageEnCours(Activite activite) {
        if (Boolean.TRUE.equals(activite.getAuProgramme())) {
            return;
        }
        List<String> erreurs = new ArrayList<>();
        if (activite.getOrdreMissionPath() == null) {
            erreurs.add("l'Ordre de Mission");
        } else if (!Boolean.TRUE.equals(activite.getOrdreMissionConforme())) {
            erreurs.add("la confirmation 'conforme à l'original' de l'Ordre de Mission");
        }
        if (!erreurs.isEmpty()) {
            throw new BusinessException(
                    "Impossible de démarrer : veuillez renseigner " + String.join(", ", erreurs) + ".");
        }
    }

    private Activite getActiviteOrThrow(UUID id) {
        return activiteRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Activité non trouvée: " + id));
    }

    private List<Agent> getAgentsDeLActivite(UUID activiteId) {
        return affectationRepository.findActivesByActiviteId(activiteId).stream()
                .map(Affectation::getAgent)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    public DisponibiliteDTO verifierDisponibilite(UUID agentId, LocalDate debut, LocalDate fin) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + agentId));
        boolean disponible = conflictService.estDisponible(agentId, debut, fin, null);

        List<Indisponibilite> indisponibilites = indisponibiliteRepository
                .findByAgentIdAndDateDebutLessThanEqualAndDateFinGreaterThanEqual(agentId, fin, debut);
        List<Affectation> affectations = affectationRepository
                .findByAgentIdAndActiviteDateDebutLessThanEqualAndActiviteDateFinGreaterThanEqual(agentId, fin, debut);

        return DisponibiliteDTO.builder()
                .agentId(agentId).agentNom(agent.getNomComplet()).disponible(disponible)
                .indisponibilites(indisponibilites.stream().map(this::convertIndisponibiliteToDTO).toList())
                .affectations(affectations.stream().map(this::convertAffectationToDTO).toList())
                .build();
    }

    public Map<String, Integer> calculerJoursMissionMensuel(YearMonth mois) {
        LocalDate debut = mois.atDay(1), fin = mois.atEndOfMonth();
        List<Agent> agents = agentRepository.findByActifTrue();
        Map<String, Integer> result = new HashMap<>();
        for (Agent agent : agents) {
            result.put(agent.getNomComplet(), calculerJoursMission(agent.getId(), debut, fin));
        }
        return result;
    }

    public Map<String, Integer> calculerJoursMissionAnnuel(int annee) {
        LocalDate debut = LocalDate.of(annee, 1, 1), fin = LocalDate.of(annee, 12, 31);
        List<Agent> agents = agentRepository.findByActifTrue();
        Map<String, Integer> result = new HashMap<>();
        for (Agent agent : agents) {
            result.put(agent.getNomComplet(), calculerJoursMission(agent.getId(), debut, fin));
        }
        return result;
    }

    public int calculerJoursMission(UUID agentId, LocalDate debut, LocalDate fin) {
        return affectationRepository.findByAgentIdAndActiviteDateDebutBetween(agentId, debut, fin)
                .stream()
                .mapToInt(a -> a.getActivite().getNombreJours() != null ? a.getActivite().getNombreJours() : 0)
                .sum();
    }

    public PlanningMensuelDTO getPlanningMensuel(YearMonth mois, Utilisateur utilisateur) {
        LocalDate debut = mois.atDay(1), fin = mois.atEndOfMonth();
        List<Activite> activites = activiteRepository.findByPeriode(debut, fin);

        List<Activite> activitesVisibles = activites.stream()
                .filter(a -> peutVoirActivite(a, utilisateur))
                .toList();

        List<UUID> activiteIds = activitesVisibles.stream().map(Activite::getId).toList();

        Map<UUID, List<Affectation>> affectationsParActivite = new HashMap<>();
        if (!activiteIds.isEmpty()) {
            for (Affectation aff : affectationRepository.findByActiviteIdInWithAgent(activiteIds)) {
                affectationsParActivite
                        .computeIfAbsent(aff.getActivite().getId(), k -> new ArrayList<>())
                        .add(aff);
            }
        }

        List<ActiviteDTO> activiteDTOs = activitesVisibles.stream()
                .map(a -> convertToDTOWithAffectations(a, affectationsParActivite.getOrDefault(a.getId(), List.of())))
                .toList();

        Map<UUID, List<ActiviteDTO>> planningParAgent = new HashMap<>();
        for (ActiviteDTO dto : activiteDTOs) {
            if (dto.getAgentIds() != null) {
                for (UUID agentId : dto.getAgentIds()) {
                    planningParAgent.computeIfAbsent(agentId, k -> new ArrayList<>()).add(dto);
                }
            }
        }

        return PlanningMensuelDTO.builder()
                .mois(mois.toString())
                .activites(activiteDTOs)
                .planningParAgent(planningParAgent)
                .build();
    }

    private boolean peutVoirActivite(Activite activite, Utilisateur utilisateur) {
        if (activite == null || utilisateur == null) return false;

        Activite.StatutActivite statut = activite.getStatut();

        if (statut == Activite.StatutActivite.BROUILLON) return true;

        if (statut == Activite.StatutActivite.EN_ATTENTE_VALIDATION
                || statut == Activite.StatutActivite.RENVOYE_POUR_CORRECTION) {
            return estUtilisateurAutoriseAuxActivitesEnValidation(utilisateur);
        }

        if (statut == Activite.StatutActivite.PLANIFIEE) {
            if (activite.getNiveauValidationActuel() != null) {
                return estUtilisateurAutoriseAuxActivitesEnValidation(utilisateur);
            }
            return true;
        }

        return true;
    }

    private boolean estUtilisateurAutoriseAuxActivitesEnValidation(Utilisateur utilisateur) {
        if (utilisateur == null || utilisateur.getProfils() == null) return false;
        Set<String> profils = utilisateur.getProfilCodes();
        if (profils == null) return false;

        Set<String> profilsAutorises = Set.of(
                ProfilCodeNormalizer.SUPER_ADMIN,
                ProfilCodeNormalizer.PLANIFICATEUR,
                ProfilCodeNormalizer.VALIDATEUR_NIVEAU_1,
                ProfilCodeNormalizer.VALIDATEUR_NIVEAU_2,
                ProfilCodeNormalizer.VALIDATEUR_NIVEAU_3
        );
        for (String p : profils) {
            String normalise = ProfilCodeNormalizer.normaliser(p);
            if (profilsAutorises.contains(normalise)) return true;
        }
        return false;
    }

    private ActiviteDTO convertToDTOWithAffectations(Activite activite, List<Affectation> affectations) {
        List<UUID> agentIds = new ArrayList<>();
        List<String> agentNoms = new ArrayList<>();
        List<String> agentZonesList = new ArrayList<>();
        List<ConflitAgentDTO> conflits = new ArrayList<>();

        if (affectations != null) {
            for (Affectation aff : affectations) {
                if (aff.getAgent() != null) {
                    agentIds.add(aff.getAgent().getId());
                    agentNoms.add(aff.getAgent().getNomComplet());
                    agentZonesList.add(aff.getZoneAffectation());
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
        }

        return ActiviteDTO.builder()
                .id(activite.getId())
                .titre(activite.getTitre())
                .commentaires(activite.getCommentaires())
                .dateDebut(activite.getDateDebut())
                .dateFin(activite.getDateFin())
                .nombreJours(activite.getNombreJours())
                .lieu(activite.getLieu())
                .sourceFinancement(activite.getSourceFinancement())
                .typeLieu(activite.getTypeLieu() != null ? activite.getTypeLieu().name() : null)
                .auProgramme(activite.getAuProgramme())
                .statut(activite.getStatut().name())
                .niveauValidationActuel(activite.getNiveauValidationActuel())
                .valideParNiveau(activite.getValideParNiveau())
                .renvoyeParNiveau(activite.getRenvoyeParNiveau())
                .agentIds(agentIds)
                .agentNoms(agentNoms)
                .agentZonesList(agentZonesList)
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
                .motifRenvoi(activite.getMotifRenvoi())
                .build();
    }

    private IndisponibiliteDTO convertIndisponibiliteToDTO(Indisponibilite ind) {
        return IndisponibiliteDTO.builder()
                .id(ind.getId())
                .agentId(ind.getAgent().getId())
                .dateDebut(ind.getDateDebut())
                .dateFin(ind.getDateFin())
                .type(ind.getType().name())
                .motif(ind.getMotif())
                .build();
    }

    private AffectationDTO convertAffectationToDTO(Affectation aff) {
        return AffectationDTO.builder()
                .id(aff.getId())
                .agentId(aff.getAgent().getId())
                .agentNom(aff.getAgent().getNomComplet())
                .activiteId(aff.getActivite().getId())
                .activiteTitre(aff.getActivite().getTitre())
                .role(aff.getRole())
                .build();
    }

    @Auditable(
            action = AuditLog.Action.SUPPRESSION,
            entite = AuditLog.Entite.ACTIVITE,
            libelle = "Suppression activité",
            idSpel = "#id.toString()"
    )
    @Transactional
    public void supprimerActivite(UUID id) {
        if (!activiteRepository.existsById(id)) {
            throw new ResourceNotFoundException("Activité non trouvée: " + id);
        }
        affectationRepository.deleteByActiviteId(id);
        activiteRepository.deleteById(id);
    }

    public ActiviteDTO getActiviteById(UUID id, Utilisateur utilisateur) {
        Activite activite = getActiviteOrThrow(id);

        if (!peutVoirActivite(activite, utilisateur)) {
            throw new ResourceNotFoundException("Activité non trouvée: " + id);
        }

        return convertToDTOWithAffectations(activite, affectationRepository.findByActiviteIdWithAgent(id));
    }

    private Activite.TypeLieu parserTypeLieu(String typeLieuStr) {
        if (typeLieuStr == null || typeLieuStr.isBlank()) {
            return Activite.TypeLieu.NON_RESIDENT;
        }
        try {
            return Activite.TypeLieu.valueOf(typeLieuStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("TypeLieu invalide reçu: '{}' → NON_RESIDENT par défaut", typeLieuStr);
            return Activite.TypeLieu.NON_RESIDENT;
        }
    }

    // ============================================================
    // AUTO-PASSAGE DE STATUT
    // ============================================================

    @Transactional
    public int autoPassageEnTerminee() {
        LocalDate today = LocalDate.now();
        List<Activite> activitesATerminer = activiteRepository
                .findAllByStatutAndDateFinBefore(Activite.StatutActivite.EN_COURS, today);

        int count = 0;
        for (Activite a : activitesATerminer) {
            try {
                a.setStatut(Activite.StatutActivite.TERMINEE);
                activiteRepository.save(a);
                count++;

                try {
                    Map<String, Object> details = new HashMap<>();
                    details.put("motif", "AUTO - date de fin atteinte");
                    details.put("ancienStatut", "EN_COURS");
                    details.put("dateFin", a.getDateFin());
                    auditService.log(AuditLog.Action.CHANGEMENT_STATUT, AuditLog.Entite.ACTIVITE,
                            a.getId().toString(),
                            "Auto-passage EN_COURS → TERMINEE : " + a.getTitre(),
                            details);
                } catch (Exception ex) {
                    log.error("Erreur audit auto-terminaison '{}': {}", a.getTitre(), ex.getMessage());
                }

                log.info("Activité '{}' passée automatiquement en TERMINEE (date fin: {})",
                        a.getTitre(), a.getDateFin());
            } catch (Exception e) {
                log.error("Erreur auto-terminaison '{}': {}", a.getTitre(), e.getMessage());
            }
        }
        return count;
    }

    @Transactional
    public void autoPassageEnCours(UUID activiteId) {
        Activite activite = getActiviteOrThrow(activiteId);

        if (activite.getStatut() != Activite.StatutActivite.PLANIFIEE) return;
        if (Boolean.TRUE.equals(activite.getAuProgramme())) return;
        if (activite.getOrdreMissionPath() == null) return;
        if (!Boolean.TRUE.equals(activite.getOrdreMissionConforme())) return;

        LocalDate today = LocalDate.now();
        if (activite.getDateDebut() == null || today.isBefore(activite.getDateDebut())) {
            log.info("Activité '{}' : OM conforme mais date de début ({}) pas encore atteinte. " +
                    "Reste en PLANIFIEE.", activite.getTitre(), activite.getDateDebut());
            return;
        }

        activite.setStatut(Activite.StatutActivite.EN_COURS);
        activiteRepository.save(activite);

        try {
            Map<String, Object> details = new HashMap<>();
            details.put("motif", "AUTO - OM uploadé + date début atteinte");
            details.put("ancienStatut", "PLANIFIEE");
            auditService.log(AuditLog.Action.CHANGEMENT_STATUT, AuditLog.Entite.ACTIVITE,
                    activite.getId().toString(),
                    "Auto-passage PLANIFIEE → EN_COURS : " + activite.getTitre(),
                    details);
        } catch (Exception ex) {
            log.error("Erreur audit auto-en-cours '{}': {}", activite.getTitre(), ex.getMessage());
        }

        log.info("Activité '{}' passée automatiquement en EN_COURS (OM uploadé)", activite.getTitre());
    }

    @Transactional(readOnly = true)
    public int notifierOmManquants() {
        LocalDate today = LocalDate.now();
        List<Activite> manquants = activiteRepository
                .findPlanifieesSansOmConformeAvantDate(today);

        if (manquants.isEmpty()) {
            log.info("Aucune activité avec OM manquant.");
            return 0;
        }

        log.info("{} activité(s) avec OM manquant à notifier", manquants.size());

        try {
            emailService.notifierOmManquantsAuxPlanificateurs(manquants);
        } catch (Exception e) {
            log.error("Échec notification OM manquants: {}", e.getMessage(), e);
            return 0;
        }
        return manquants.size();
    }
    /**
     * ✅ Passe en EN_COURS les activités PLANIFIEE dont la date de début est atteinte
     * et qui ont un OM conforme (ou qui sont au programme).
     * Retourne le nombre d'activités mises à jour.
     */
    @Transactional
    public int autoPassageEnCours() {
        LocalDate aujourdHui = LocalDate.now();
        List<Activite> activitesADemarrer = activiteRepository.findPlanifieesQuiDoiventDemarrer(aujourdHui);

        int count = 0;
        for (Activite activite : activitesADemarrer) {
            // Vérifier si l'OM est présent et conforme (sauf si au programme)
            boolean omOk = activite.getAuProgramme() ||
                    (activite.getOrdreMissionPath() != null && activite.getOrdreMissionConforme());

            if (omOk) {
                activite.setStatut(Activite.StatutActivite.EN_COURS);
                activiteRepository.save(activite);
                count++;
                log.info("✅ Activité '{}' (ID: {}) passée automatiquement en EN_COURS",
                        activite.getTitre(), activite.getId());
            } else {
                log.warn("⚠️ Activité '{}' (ID: {}) commence aujourd'hui mais l'OM est manquant ou non conforme. Reste en PLANIFIEE.",
                        activite.getTitre(), activite.getId());
            }
        }
        return count;
    }
}
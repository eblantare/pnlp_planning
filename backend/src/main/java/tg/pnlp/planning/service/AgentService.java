package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tg.pnlp.planning.dto.AgentDTO;
import tg.pnlp.planning.entity.Agent;
import tg.pnlp.planning.exception.ResourceNotFoundException;
import tg.pnlp.planning.repository.AgentRepository;
import tg.pnlp.planning.exception.BusinessException;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import tg.pnlp.planning.audit.Auditable;
import tg.pnlp.planning.entity.AuditLog;

@Service
@RequiredArgsConstructor
@Slf4j
public class AgentService {

    private final AgentRepository agentRepository;

    public List<AgentDTO> getAllAgents() {
        return agentRepository.findAll().stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public AgentDTO getAgentById(UUID id) {
        Agent agent = agentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + id));
        return convertToDTO(agent);
    }

    @Auditable(
            action = AuditLog.Action.CREATION,
            entite = AuditLog.Entite.AGENT,
            libelle = "Création agent",
            libelleSpel = "#result.prenom + ' ' + #result.nom"
    )
    @Transactional
    public AgentDTO createAgent(AgentDTO dto) {
        if (dto.getEmail() != null && !dto.getEmail().trim().isEmpty()) {
            if (agentRepository.existsByEmail(dto.getEmail())) {
                throw new BusinessException("Un agent avec cet email existe déjà : " + dto.getEmail());
            }
        }

        Agent agent = Agent.builder()
                .nom(dto.getNom())
                .prenom(dto.getPrenom())
                .email(dto.getEmail())
                .telephone(dto.getTelephone())
                .poste(dto.getPoste())
                .unite(dto.getUnite())
                .actif(false)
                .roleSpecial(parserRoleSpecial(dto.getRoleSpecial()))  // ✅ NOUVEAU
                .build();

        agent = agentRepository.save(agent);
        log.info("Agent créé (inactif): {} (Unité: {}, Rôle: {})",
                agent.getNomComplet(), agent.getUnite(), agent.getRoleSpecial());
        return convertToDTO(agent);
    }

    @Auditable(
            action = AuditLog.Action.SUPPRESSION,
            entite = AuditLog.Entite.AGENT,
            libelle = "Désactivation agent",
            idSpel = "#id.toString()"
    )
    @Transactional
    public AgentDTO updateAgent(UUID id, AgentDTO dto) {
        Agent agent = agentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + id));

        agent.setNom(dto.getNom());
        agent.setPrenom(dto.getPrenom());
        agent.setEmail(dto.getEmail());
        agent.setTelephone(dto.getTelephone());
        agent.setPoste(dto.getPoste());
        agent.setUnite(dto.getUnite());
        agent.setRoleSpecial(parserRoleSpecial(dto.getRoleSpecial()));  // ✅ NOUVEAU

        agent = agentRepository.save(agent);
        return convertToDTO(agent);
    }

    @Transactional
    public void deleteAgent(UUID id) {
        Agent agent = agentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + id));
        agent.setActif(false);
        agentRepository.save(agent);
        log.info("Agent désactivé: {}", agent.getNomComplet());
    }

    private AgentDTO convertToDTO(Agent agent) {
        return AgentDTO.builder()
                .id(agent.getId())
                .nom(agent.getNom())
                .prenom(agent.getPrenom())
                .email(agent.getEmail())
                .telephone(agent.getTelephone())
                .poste(agent.getPoste())
                .unite(agent.getUnite())
                .actif(agent.getActif())
                .roleSpecial(agent.getRoleSpecial() != null
                        ? agent.getRoleSpecial().name() : "AUCUN")   // ✅ NOUVEAU
                .build();
    }

    @Transactional
    public AgentDTO changerStatut(UUID id, Boolean actif) {
        Agent agent = agentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Agent non trouvé: " + id));

        agent.setActif(actif);
        agent = agentRepository.save(agent);

        log.info("Statut de l'agent {} changé en: {}",
                agent.getNomComplet(), actif ? "ACTIF" : "INACTIF");
        return convertToDTO(agent);
    }

    // ✅ NOUVEAU : parse safe du rôle (défaut AUCUN si null/invalide)
    private Agent.RoleSpecial parserRoleSpecial(String valeur) {
        if (valeur == null || valeur.isBlank()) return Agent.RoleSpecial.AUCUN;
        try {
            return Agent.RoleSpecial.valueOf(valeur.toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("roleSpecial invalide reçu: '{}' → AUCUN par défaut", valeur);
            return Agent.RoleSpecial.AUCUN;
        }
    }
}
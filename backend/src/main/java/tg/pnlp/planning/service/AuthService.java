package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tg.pnlp.planning.dto.LoginRequest;
import tg.pnlp.planning.dto.LoginResponse;
import tg.pnlp.planning.dto.UtilisateurDTO;
import tg.pnlp.planning.entity.AuditLog;
import tg.pnlp.planning.entity.Profil;
import tg.pnlp.planning.entity.Utilisateur;
import tg.pnlp.planning.exception.BusinessException;
import tg.pnlp.planning.repository.UtilisateurRepository;
import tg.pnlp.planning.security.JwtService;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

    private final UtilisateurRepository utilisateurRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditService auditService;   // ✅ AJOUT Lot 3

    @Transactional
    public LoginResponse login(LoginRequest request) {
        // ✅ Charger l'utilisateur AVEC ses profils
        Utilisateur user = utilisateurRepository.findByUsernameWithProfils(request.getUsername())
                .orElse(null);

        if (user == null) {
            // ✅ NOUVEAU : log d'échec (username inconnu)
            loggerEchecConnexion(request.getUsername(), "Utilisateur inexistant");
            throw new BusinessException("Nom d'utilisateur ou mot de passe incorrect");
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            // ✅ NOUVEAU : log d'échec (mauvais mot de passe)
            loggerEchecConnexion(request.getUsername(), "Mot de passe incorrect");
            throw new BusinessException("Nom d'utilisateur ou mot de passe incorrect");
        }

        if (!user.getActif()) {
            // ✅ NOUVEAU : log d'échec (compte inactif)
            loggerEchecConnexion(request.getUsername(), "Compte inactif");
            throw new BusinessException("Votre compte est inactif. Contactez l'administrateur.");
        }

        user.setDerniereConnexion(LocalDateTime.now());
        utilisateurRepository.save(user);

        String token = jwtService.genererToken(user);

        log.info("Connexion réussie pour: {} (profils: {})",
                user.getUsername(), user.getProfilCodes());

        // ✅ NOUVEAU : log de connexion réussie
        try {
            Map<String, Object> details = new HashMap<>();
            details.put("methode", "PASSWORD");
            details.put("profils", user.getProfilCodes());

            auditService.logAvecUtilisateur(
                    AuditLog.Action.CONNEXION,
                    AuditLog.Entite.AUTHENTIFICATION,
                    user.getId(),
                    user.getUsername(),
                    user.getAgent() != null ? user.getAgent().getNomComplet() : user.getUsername(),
                    user.getId().toString(),
                    "Connexion réussie : " + user.getUsername(),
                    details
            );
        } catch (Exception e) {
            log.error("Erreur log audit connexion: {}", e.getMessage());
        }

        return LoginResponse.builder()
                .token(token)
                .tokenType("Bearer")
                .expiresIn(jwtService.getExpirationMs())
                .utilisateur(convertToDTO(user))
                .build();
    }

    public UtilisateurDTO getCurrentUser(UUID userId) {
        Utilisateur user = utilisateurRepository.findById(userId)
                .orElseThrow(() -> new BusinessException("Utilisateur non trouvé"));
        return convertToDTO(user);
    }

    /**
     * ✅ NOUVEAU : log d'échec de connexion
     */
    private void loggerEchecConnexion(String usernameTente, String raison) {
        try {
            Map<String, Object> details = new HashMap<>();
            details.put("raison", raison);
            details.put("usernameTente", usernameTente);

            auditService.logAvecUtilisateur(
                    AuditLog.Action.CONNEXION,
                    AuditLog.Entite.AUTHENTIFICATION,
                    null,
                    usernameTente,
                    null,
                    null,
                    "Échec de connexion : " + usernameTente + " (" + raison + ")",
                    details
            );
        } catch (Exception e) {
            log.error("Erreur log audit échec connexion: {}", e.getMessage());
        }
    }

    private UtilisateurDTO convertToDTO(Utilisateur user) {
        List<UUID> profilIds = new ArrayList<>();
        List<String> profilCodes = new ArrayList<>();
        List<String> profilLibelles = new ArrayList<>();

        if (user.getProfils() != null) {
            user.getProfils().stream()
                    .sorted(Comparator.comparing(Profil::getCode))
                    .forEach(p -> {
                        profilIds.add(p.getId());
                        profilCodes.add(p.getCode());
                        profilLibelles.add(p.getLibelle());
                    });
        }

        UtilisateurDTO.UtilisateurDTOBuilder builder = UtilisateurDTO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .profilIds(profilIds)
                .profilCodes(profilCodes)
                .profilLibelles(profilLibelles)
                .actif(user.getActif())
                .derniereConnexion(user.getDerniereConnexion())
                .createdAt(user.getCreatedAt());

        if (user.getAgent() != null) {
            builder.agentId(user.getAgent().getId())
                    .agentNom(user.getAgent().getNomComplet());
        }

        return builder.build();
    }
}
package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tg.pnlp.planning.dto.ForgotPasswordRequest;
import tg.pnlp.planning.dto.ResetPasswordRequest;
import tg.pnlp.planning.entity.AuditLog;
import tg.pnlp.planning.entity.PasswordResetToken;
import tg.pnlp.planning.entity.Utilisateur;
import tg.pnlp.planning.exception.BusinessException;
import tg.pnlp.planning.repository.PasswordResetTokenRepository;
import tg.pnlp.planning.repository.UtilisateurRepository;
import tg.pnlp.planning.util.PasswordValidator;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetService {

    private final UtilisateurRepository utilisateurRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;   // ✅ AJOUT Lot 3

    @Value("${app.password-reset.token-expiration-minutes:30}")
    private int expirationMinutes;

    /**
     * Étape 1 : Demande de réinitialisation (envoi de l'email).
     */
    @Transactional
    public void demanderReinitialisation(ForgotPasswordRequest request) {

        Utilisateur user = utilisateurRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new BusinessException(
                        "Aucun compte n'est associé à cet email"));

        if (!Boolean.TRUE.equals(user.getActif())) {
            throw new BusinessException(
                    "Votre compte est inactif. Contactez l'administrateur.");
        }

        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new BusinessException(
                    "Aucun email n'est associé à ce compte.");
        }

        tokenRepository.deleteByUtilisateur(user);

        String token = UUID.randomUUID().toString();

        PasswordResetToken resetToken = PasswordResetToken.builder()
                .token(token)
                .utilisateur(user)
                .expiresAt(LocalDateTime.now().plusMinutes(expirationMinutes))
                .used(false)
                .build();

        tokenRepository.save(resetToken);

        // ✅ NOUVEAU : log de la demande
        try {
            Map<String, Object> details = new HashMap<>();
            details.put("email", user.getEmail());
            details.put("demandePar", "UTILISATEUR");

            auditService.logAvecUtilisateur(
                    AuditLog.Action.RESET_PASSWORD,
                    AuditLog.Entite.AUTHENTIFICATION,
                    user.getId(),
                    user.getUsername(),
                    user.getAgent() != null ? user.getAgent().getNomComplet() : user.getUsername(),
                    user.getId().toString(),
                    "Demande de réinitialisation mot de passe",
                    details
            );
        } catch (Exception e) {
            log.error("Erreur log audit demande reset: {}", e.getMessage());
        }

        final Utilisateur userRef = user;
        final String tokenRef = token;
        final String emailRef = user.getEmail();

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            emailService.envoyerEmailReinitialisation(userRef, tokenRef);
                        } catch (Exception e) {
                            log.error("❌ Échec envoi email de réinitialisation à {} : {}",
                                    emailRef, e.getMessage(), e);
                        }
                    }
                }
        );

        log.info("Demande de réinitialisation enregistrée pour: {}", emailRef);
    }

    public boolean verifierToken(String token) {
        return tokenRepository.findValidToken(token, LocalDateTime.now()).isPresent();
    }

    @Transactional
    public void reinitialiserMotDePasse(ResetPasswordRequest request) {

        PasswordValidator.valider(request.getNouveauMotDePasse());

        PasswordResetToken resetToken = tokenRepository
                .findValidToken(request.getToken(), LocalDateTime.now())
                .orElseThrow(() -> new BusinessException(
                        "Lien de réinitialisation invalide ou expiré"));

        Utilisateur user = resetToken.getUtilisateur();

        user.setPassword(passwordEncoder.encode(request.getNouveauMotDePasse()));
        utilisateurRepository.save(user);

        resetToken.setUsed(true);
        tokenRepository.save(resetToken);

        tokenRepository.deleteExpired(LocalDateTime.now());

        log.info("Mot de passe réinitialisé pour: {}", user.getUsername());

        // ✅ NOUVEAU : log du changement effectif
        try {
            Map<String, Object> details = new HashMap<>();
            details.put("methode", "TOKEN_RESET");

            auditService.logAvecUtilisateur(
                    AuditLog.Action.CHANGEMENT_MOT_DE_PASSE,
                    AuditLog.Entite.AUTHENTIFICATION,
                    user.getId(),
                    user.getUsername(),
                    user.getAgent() != null ? user.getAgent().getNomComplet() : user.getUsername(),
                    user.getId().toString(),
                    "Mot de passe réinitialisé via token",
                    details
            );
        } catch (Exception e) {
            log.error("Erreur log audit changement mdp: {}", e.getMessage());
        }
    }
}
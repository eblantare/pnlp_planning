package tg.pnlp.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tg.pnlp.planning.entity.Activite;
import tg.pnlp.planning.entity.Agent;
import tg.pnlp.planning.entity.ArchiveDocument;
import tg.pnlp.planning.entity.AuditLog;
import tg.pnlp.planning.entity.Utilisateur;
import tg.pnlp.planning.repository.AgentRepository;
import tg.pnlp.planning.repository.ArchiveDocumentRepository;
import tg.pnlp.planning.security.ProfilCodeNormalizer;
import tg.pnlp.planning.repository.UtilisateurRepository;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailService {

    private final FileStorageService fileStorageService;
    private final EmailSender emailSender;
    private final ArchiveDocumentRepository archiveDocumentRepository;
    private final AgentRepository agentRepository;
    private final AuditService auditService;   // ✅ AJOUT Lot 3
    private final UtilisateurRepository utilisateurRepository;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    private static final DateTimeFormatter DF = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // ============================================================
    // TDR
    // ============================================================
    public void envoyerTdrAuxAgents(Activite activite, List<Agent> agents) {
        if (activite == null) return;

        if (activite.getTdrPath() == null) {
            log.warn("Aucun TDR attaché pour '{}'", activite.getTitre());
            return;
        }

        List<Agent> tousDestinataires = fusionnerDestinataires(agents);

        if (tousDestinataires.isEmpty()) {
            log.warn("Aucun destinataire pour l'envoi TDR de '{}'", activite.getTitre());
            return;
        }

        String corpsTexte = buildEmailTdrCorpsTexte(activite);
        String corpsHtml = buildEmailTdrCorpsHtml(activite);

        byte[] fichier = fileStorageService.load(activite.getTdrPath());
        String nomPieceJointe = construireNomPieceJointe(
                "Termes de référence", activite.getTitre(), activite.getTdrFilename()
        );

        archiverDocument(activite, ArchiveDocument.TypeDocument.TDR, nomPieceJointe, fichier);

        int envoyes = 0, echecs = 0;

        for (Agent agent : tousDestinataires) {
            if (agent.getEmail() == null || agent.getEmail().isBlank()) {
                log.warn("Agent sans email: {} {}", agent.getPrenom(), agent.getNom());
                echecs++;
                continue;
            }
            try {
                emailSender.sendEmail(
                        agent.getEmail(),
                        "PNLP - Termes de référence : " + activite.getTitre(),
                        corpsTexte,
                        corpsHtml,
                        nomPieceJointe,
                        fichier
                );
                envoyes++;
                log.info("TDR envoyé à: {} ({})", agent.getEmail(), agent.getRoleSpecial());
            } catch (Exception e) {
                log.error("Échec envoi TDR à {}: {}", agent.getEmail(), e.getMessage());
                echecs++;
            }
        }
        log.info("Envoi TDR terminé pour '{}': {} envoyés, {} échecs (destinataires uniques: {})",
                activite.getTitre(), envoyes, echecs, tousDestinataires.size());

        // ✅ NOUVEAU : log audit de l'envoi automatique
        try {
            Map<String, Object> details = new HashMap<>();
            details.put("declenchePar", "AUTO");
            details.put("typeDocument", "TDR");
            details.put("nbEnvoyes", envoyes);
            details.put("nbEchecs", echecs);
            details.put("nbDestinataires", tousDestinataires.size());

            auditService.log(AuditLog.Action.ENVOI_EMAIL, AuditLog.Entite.EMAIL,
                    activite.getId() != null ? activite.getId().toString() : null,
                    "Envoi automatique TDR : " + activite.getTitre()
                            + " (" + envoyes + " envoyés, " + echecs + " échecs)",
                    details);
        } catch (Exception e) {
            log.error("Erreur log audit envoiTdr: {}", e.getMessage());
        }
    }

    private List<Agent> fusionnerDestinataires(List<Agent> agentsAffectes) {
        Map<UUID, Agent> parId = new LinkedHashMap<>();

        if (agentsAffectes != null) {
            for (Agent a : agentsAffectes) {
                if (a != null && a.getId() != null) {
                    parId.put(a.getId(), a);
                }
            }
        }
        int nbAffectes = parId.size();

        List<Agent> automatiques = agentRepository.findDestinatairesAutomatiques();
        int nbAutoAjoutes = 0;
        for (Agent a : automatiques) {
            if (a != null && a.getId() != null && !parId.containsKey(a.getId())) {
                parId.put(a.getId(), a);
                nbAutoAjoutes++;
            }
        }

        if (nbAutoAjoutes > 0 || nbAffectes > 0) {
            log.info("Fusion destinataires TDR : {} affecté(s) + {} auto ajouté(s) = {} unique(s)",
                    nbAffectes, nbAutoAjoutes, parId.size());
        }

        return new ArrayList<>(parId.values());
    }

    // ============================================================
    // ORDRE DE MISSION + LETTRE D'INVITATION
    // ============================================================
    public void envoyerOrdreMissionAuxAgents(Activite activite, List<Agent> agents) {
        if (agents == null || agents.isEmpty()) {
            log.warn("Aucun agent pour l'ordre de mission de '{}'", activite.getTitre());
            return;
        }
        if (activite.getOrdreMissionPath() == null) {
            log.warn("Aucun Ordre de Mission attaché pour '{}'", activite.getTitre());
            return;
        }

        String corps = buildEmailOrdreMissionCorps(activite);

        List<EmailSender.Attachment> piecesJointes = new ArrayList<>();

        byte[] om = fileStorageService.load(activite.getOrdreMissionPath());
        String nomOm = construireNomPieceJointe(
                "Ordre de mission", activite.getTitre(), activite.getOrdreMissionFilename()
        );
        piecesJointes.add(new EmailSender.Attachment(nomOm, om));

        archiverDocument(activite, ArchiveDocument.TypeDocument.ORDRE_MISSION, nomOm, om);

        if (activite.getLettreInvitationPath() != null) {
            byte[] lettre = fileStorageService.load(activite.getLettreInvitationPath());
            String nomLettre = construireNomPieceJointe(
                    "Lettre d'invitation", activite.getTitre(),
                    activite.getLettreInvitationFilename()
            );
            piecesJointes.add(new EmailSender.Attachment(nomLettre, lettre));

            archiverDocument(activite, ArchiveDocument.TypeDocument.LETTRE_INVITATION, nomLettre, lettre);
        }

        int envoyes = 0, echecs = 0;

        for (Agent agent : agents) {
            if (agent.getEmail() == null || agent.getEmail().isBlank()) {
                echecs++;
                continue;
            }
            try {
                emailSender.sendEmail(
                        agent.getEmail(),
                        "PNLP - Ordre de mission : " + activite.getTitre(),
                        corps, null,
                        piecesJointes
                );
                envoyes++;
                log.info("Ordre de mission envoyé à: {} ({} pièce(s) jointe(s))",
                        agent.getEmail(), piecesJointes.size());
            } catch (Exception e) {
                log.error("Échec envoi OM à {}: {}", agent.getEmail(), e.getMessage());
                echecs++;
            }
        }
        log.info("Envoi OM terminé pour '{}': {} envoyés, {} échecs",
                activite.getTitre(), envoyes, echecs);

        // ✅ NOUVEAU : log audit de l'envoi automatique
        try {
            Map<String, Object> details = new HashMap<>();
            details.put("declenchePar", "AUTO");
            details.put("typeDocument", "ORDRE_MISSION");
            details.put("nbEnvoyes", envoyes);
            details.put("nbEchecs", echecs);
            details.put("nbDestinataires", agents.size());
            details.put("avecLettre", activite.getLettreInvitationPath() != null);

            auditService.log(AuditLog.Action.ENVOI_EMAIL, AuditLog.Entite.EMAIL,
                    activite.getId() != null ? activite.getId().toString() : null,
                    "Envoi automatique Ordre de Mission : " + activite.getTitre()
                            + " (" + envoyes + " envoyés, " + echecs + " échecs)",
                    details);
        } catch (Exception e) {
            log.error("Erreur log audit envoiOm: {}", e.getMessage());
        }
    }

    // ============================================================
    // NOTIFICATIONS DE VALIDATION (INCHANGÉES)
    // ============================================================
    public void envoyerNotificationValidation(Utilisateur validateur, Activite activite, int niveau) {
        if (validateur.getEmail() == null || validateur.getEmail().isBlank()) return;
        try {
            emailSender.sendSimpleEmail(
                    validateur.getEmail(),
                    "PNLP - Activité en attente de validation N" + niveau + " : " + activite.getTitre(),
                    "Bonjour " + validateur.getUsername() + ",\n\n"
                            + "Une activité nécessite votre validation (niveau " + niveau + ").\n\n"
                            + "Titre : " + activite.getTitre() + "\n"
                            + "Période : " + formatDate(activite.getDateDebut())
                            + " au " + formatDate(activite.getDateFin()) + "\n"
                            + "Lieu : " + (activite.getLieu() != null ? activite.getLieu() : "-") + "\n\n"
                            + "Connectez-vous à l'application pour traiter les conflits et valider.\n\n"
                            + "Cordialement,\nLe PNLP"
            );
            log.info("Notif validation N{} envoyée à {}", niveau, validateur.getEmail());
        } catch (Exception e) {
            log.error("Échec notif validation: {}", e.getMessage());
        }
    }

    public void envoyerNotificationRenvoiPlanificateur(Utilisateur planificateur, Activite activite, String motif) {
        if (planificateur.getEmail() == null || planificateur.getEmail().isBlank()) return;
        try {
            emailSender.sendSimpleEmail(
                    planificateur.getEmail(),
                    "PNLP - Activité renvoyée pour correction : " + activite.getTitre(),
                    "Bonjour " + planificateur.getUsername() + ",\n\n"
                            + "L'activité \"" + activite.getTitre() + "\" vous a été renvoyée pour correction.\n\n"
                            + "Motif : " + motif + "\n\n"
                            + "Merci de corriger et resoumettre.\n\n"
                            + "Cordialement,\nLe PNLP"
            );
            log.info("Notif renvoi envoyée à {}", planificateur.getEmail());
        } catch (Exception e) {
            log.error("Échec notif renvoi: {}", e.getMessage());
        }
    }

    public void envoyerNotificationValidationFinale(Utilisateur createur, Activite activite) {
        if (createur.getEmail() == null || createur.getEmail().isBlank()) return;
        try {
            emailSender.sendSimpleEmail(
                    createur.getEmail(),
                    "PNLP - Activité validée : " + activite.getTitre(),
                    "Bonjour " + createur.getUsername() + ",\n\n"
                            + "Bonne nouvelle : l'activité \"" + activite.getTitre() + "\" a été validée.\n"
                            + "Elle est maintenant planifiée.\n\n"
                            + "Cordialement,\nLe PNLP"
            );
            log.info("Notif validation finale envoyée à {}", createur.getEmail());
        } catch (Exception e) {
            log.error("Échec notif validation finale: {}", e.getMessage());
        }
    }

    /**
     * ✅ NOUVEAU : Notifie tous les planificateurs actifs des activités
     * dont la date de début est atteinte mais l'OM n'est pas encore conforme.
     */
    public void notifierOmManquantsAuxPlanificateurs(List<Activite> activites) {
        if (activites == null || activites.isEmpty()) return;

        // Récupérer tous les planificateurs actifs
        List<Utilisateur> planificateurs = utilisateurRepository
                .findByProfilCode(ProfilCodeNormalizer.PLANIFICATEUR);
        if (planificateurs == null || planificateurs.isEmpty()) {
            log.warn("Aucun planificateur actif trouvé pour notifier OM manquants");
            return;
        }

        // Construire le corps HTML
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head>");
        html.append("<body style='font-family: Arial, sans-serif; background: #F3F4F6; padding: 20px; margin: 0;'>");
        html.append("<div style='max-width: 700px; margin: 0 auto; background: white; border-radius: 12px; overflow: hidden; box-shadow: 0 4px 12px rgba(0,0,0,0.1);'>");

        // Header
        html.append("<div style='background-color: #1B5E20; padding: 30px; text-align: center;'>");
        html.append("<h1 style='color: white; margin: 0; font-size: 22px;'>PNLP Planning</h1>");
        html.append("<p style='color: #E8F5E9; margin: 8px 0 0 0; font-size: 13px;'>Programme National de Lutte contre le Paludisme</p>");
        html.append("</div>");

        // Bandeau alerte
        html.append("<div style='background-color: #FEE2E2; border-left: 5px solid #DC2626; padding: 16px 20px;'>");
        html.append("<table width='100%' border='0' cellspacing='0' cellpadding='0'><tr>");
        html.append("<td valign='top' width='30' style='font-size: 22px;'>⚠️</td>");
        html.append("<td valign='top' style='padding-left: 10px;'>");
        html.append("<strong style='color: #991B1B; font-size: 15px; display: block; margin-bottom: 4px;'>");
        html.append("Ordres de Mission manquants</strong>");
        html.append("<span style='color: #7F1D1D; font-size: 13px; line-height: 1.5;'>");
        html.append("<strong>").append(activites.size()).append("</strong> activité(s) " +
                "ont atteint leur date de début sans Ordre de Mission conforme. ");
        html.append("Veuillez uploader l'OM pour que les activités basculent automatiquement en <strong>EN_COURS</strong>.");
        html.append("</span></td></tr></table></div>");

        // Corps
        html.append("<div style='padding: 24px;'>");
        html.append("<p style='color: #374151; line-height: 1.6;'>Bonjour,</p>");
        html.append("<p style='color: #374151; line-height: 1.6;'>");
        html.append("Voici la liste des activités en attente d'un Ordre de Mission conforme :");
        html.append("</p>");

        // Tableau des activités
        html.append("<table width='100%' border='0' cellspacing='0' cellpadding='6' ");
        html.append("style='background: #F9FAFB; border-radius: 8px; margin: 20px 0; font-size: 13px;'>");
        html.append("<thead><tr style='background: #E5E7EB;'>");
        html.append("<th align='left' style='padding: 10px;'>Titre</th>");
        html.append("<th align='left' style='padding: 10px;'>Date début</th>");
        html.append("<th align='left' style='padding: 10px;'>Lieu</th>");
        html.append("<th align='left' style='padding: 10px;'>Participants</th>");
        html.append("</tr></thead><tbody>");

        for (Activite a : activites) {
            html.append("<tr>");
            html.append("<td style='padding: 8px 10px; border-bottom: 1px solid #E5E7EB;'>")
                    .append(escapeHtml(a.getTitre())).append("</td>");
            html.append("<td style='padding: 8px 10px; border-bottom: 1px solid #E5E7EB;'>")
                    .append(a.getDateDebut() != null ? a.getDateDebut().format(DF) : "-").append("</td>");
            html.append("<td style='padding: 8px 10px; border-bottom: 1px solid #E5E7EB;'>")
                    .append(escapeHtml(a.getLieu() != null ? a.getLieu() : "-")).append("</td>");
            html.append("<td style='padding: 8px 10px; border-bottom: 1px solid #E5E7EB;'>")
                    .append("-").append("</td>");
            html.append("</tr>");
        }

        html.append("</tbody></table>");

        html.append("<p style='color: #374151; line-height: 1.6;'>");
        html.append("Connectez-vous à l'application pour uploader les OM manquants.");
        html.append("</p>");
        html.append("<p style='color: #374151; line-height: 1.6;'>Cordialement,<br><strong>Le PNLP</strong></p>");

        // Bouton
        String lienApp = frontendUrl != null ? frontendUrl : "#";
        html.append("<table width='100%' style='margin: 24px 0 10px 0;'><tr><td align='center'>");
        html.append("<table><tr><td align='center' bgcolor='#2E7D32' style='border-radius: 8px;'>");
        html.append("<a href='").append(lienApp).append("' target='_blank' ");
        html.append("style='font-size: 14px; color: #ffffff; text-decoration: none; ");
        html.append("padding: 12px 24px; border-radius: 8px; display: inline-block; font-weight: bold;'>");
        html.append("Accéder à l'application</a></td></tr></table>");
        html.append("</td></tr></table>");

        html.append("</div>");
        html.append("<div style='background: #F9FAFB; padding: 20px; text-align: center; border-top: 1px solid #E5E7EB;'>");
        html.append("<p style='color: #9CA3AF; font-size: 12px; margin: 0;'>© 2026 PNLP</p>");
        html.append("</div></div></body></html>");

        String corpsHtml = html.toString();
        String sujet = "[PNLP] ⚠️ " + activites.size() + " activité(s) sans Ordre de Mission";

        int envoyes = 0, echecs = 0;
        for (Utilisateur p : planificateurs) {
            if (p.getEmail() == null || p.getEmail().isBlank()) {
                echecs++;
                continue;
            }
            try {
                emailSender.sendEmail(
                        p.getEmail(),
                        sujet,
                        "Veuillez consulter l'application : " + activites.size() + " activité(s) sans OM.",
                        corpsHtml,
                        null, null
                );
                envoyes++;
                log.info("Notif OM manquants envoyée à {}", p.getEmail());
            } catch (Exception e) {
                log.error("Échec notif OM manquants à {}: {}", p.getEmail(), e.getMessage());
                echecs++;
            }
        }

        log.info("Notification OM manquants terminée : {} envoyés, {} échecs",
                envoyes, echecs);
    }
    public void notifierChangementStatut(Activite activite, List<Agent> agents, String typeChangement) {
        if (agents == null || agents.isEmpty()) return;

        String sujet, corps;

        switch (typeChangement) {
            case "BROUILLON" -> {
                sujet = "PNLP - Activité en cours de modification : " + activite.getTitre();
                corps = "L'activité \"" + activite.getTitre() + "\" est en cours de modification.";
            }
            case "ANNULEE" -> {
                sujet = "PNLP - Activité annulée : " + activite.getTitre();
                corps = "L'activité \"" + activite.getTitre() + "\" a été ANNULÉE.";
            }
            case "REPORTEE" -> {
                sujet = "PNLP - Activité reportée : " + activite.getTitre();
                corps = "L'activité \"" + activite.getTitre() + "\" a été REPORTÉE.";
            }
            default -> { return; }
        }

        for (Agent agent : agents) {
            if (agent.getEmail() == null || agent.getEmail().isBlank()) continue;
            try {
                emailSender.sendSimpleEmail(agent.getEmail(), sujet, corps);
                log.info("Notification '{}' envoyée à: {}", typeChangement, agent.getEmail());
            } catch (Exception e) {
                log.error("Échec notification à {}: {}", agent.getEmail(), e.getMessage());
            }
        }
    }

    // ============================================================
    // RESET PASSWORD (INCHANGÉ)
    // ============================================================
    public void envoyerEmailReinitialisation(Utilisateur user, String token) {
        try {
            String resetLink = frontendUrl + "/reset-password?token=" + token;

            String textBody = "Bonjour " + user.getUsername() + ",\n\n"
                    + "Vous avez demandé la réinitialisation de votre mot de passe.\n\n"
                    + "Cliquez sur le lien suivant pour réinitialiser :\n"
                    + resetLink + "\n\n"
                    + "Ce lien est valide pendant 30 minutes.\n\n"
                    + "Cordialement,\nLe PNLP";

            emailSender.sendEmail(
                    user.getEmail(),
                    "PNLP Planning - Réinitialisation de votre mot de passe",
                    textBody,
                    buildEmailResetHtml(user, resetLink),
                    null, null
            );

            log.info("Email de réinitialisation envoyé à: {}", user.getEmail());
        } catch (Exception e) {
            log.error("Erreur envoi email à {}: {}", user.getEmail(), e.getMessage());
            throw new RuntimeException("Impossible d'envoyer l'email de réinitialisation", e);
        }
    }

    // ============================================================
    // ARCHIVAGE AUTOMATIQUE
    // ============================================================
    private void archiverDocument(Activite activite, ArchiveDocument.TypeDocument type,
                                  String nomFichier, byte[] contenu) {
        try {
            if (contenu == null || contenu.length == 0) {
                log.warn("Contenu vide, archivage ignoré pour {} ({})", type, nomFichier);
                return;
            }
            ArchiveDocument archive = ArchiveDocument.builder()
                    .typeDocument(type)
                    .titreActivite(activite.getTitre() != null ? activite.getTitre() : "Sans titre")
                    .activiteId(activite.getId())
                    .nomFichier(nomFichier)
                    .contenuBase64(Base64.getEncoder().encodeToString(contenu))
                    .build();
            archiveDocumentRepository.save(archive);
            log.info("✅ Document archivé: {} - {}", type, nomFichier);
        } catch (Exception e) {
            log.error("❌ Échec archivage document {}: {}", type, e.getMessage());
        }
    }

    // ============================================================
    // HELPERS
    // ============================================================
    private String formatDate(java.time.LocalDate d) {
        return d != null ? d.format(DF) : "?";
    }

    private String construireNomPieceJointe(String typeDocument, String titreActivite, String originalFilename) {
        String extension = ".pdf";
        if (originalFilename != null && originalFilename.contains(".")) {
            extension = originalFilename.substring(originalFilename.lastIndexOf('.'));
        }
        String titrePropre = (titreActivite != null && !titreActivite.isBlank())
                ? titreActivite.replaceAll("[\\\\/:*?\"<>|]", "_").trim()
                : "activite";
        if (titrePropre.length() > 60) {
            titrePropre = titrePropre.substring(0, 60);
        }
        return typeDocument + " - " + titrePropre + extension;
    }

    private String buildEmailTdrCorpsTexte(Activite activite) {
        String dateDebut = formatDate(activite.getDateDebut());
        String dateFin = formatDate(activite.getDateFin());
        String lieu = activite.getLieu() != null ? activite.getLieu() : "-";
        return "Bonjour Mesdames/Messieurs,\n\n"
                + "⚠️ PLANIFICATION PROVISOIRE\n"
                + "La planification des acteurs sur cette activité est provisoire et peut être "
                + "modifiée jusqu'à la validation finale. Vous recevrez une notification "
                + "en cas de changement.\n\n"
                + "Veuillez trouver ci-joint les termes de référence relatifs à \""
                + activite.getTitre() + "\" qui se tiendra du " + dateDebut
                + " au " + dateFin + " à " + lieu + ".\n\n"
                + "NB : la lettre d'information vous parviendra dès sa signature par l'autorité.\n\n"
                + "Merci et bonne réception.\n\nCordialement,\nLe PNLP";
    }

    private String buildEmailTdrCorpsHtml(Activite activite) {
        String dateDebut = formatDate(activite.getDateDebut());
        String dateFin = formatDate(activite.getDateFin());
        String lieu = activite.getLieu() != null ? activite.getLieu() : "-";
        String titre = activite.getTitre() != null ? activite.getTitre() : "activité";

        String lienApp = frontendUrl != null ? frontendUrl : "#";

        return "<!DOCTYPE html>"
                + "<html><head><meta charset='UTF-8'></head>"
                + "<body style='font-family: Arial, sans-serif; background: #F3F4F6; padding: 20px; margin: 0;'>"
                + "<div style='max-width: 600px; margin: 0 auto; background: white; border-radius: 12px; overflow: hidden; box-shadow: 0 4px 12px rgba(0,0,0,0.1);'>"

                + "<div style='background-color: #1B5E20; padding: 30px; text-align: center;'>"
                + "<h1 style='color: white; margin: 0; font-size: 24px;'>PNLP Planning</h1>"
                + "<p style='color: #E8F5E9; margin: 8px 0 0 0; font-size: 14px;'>Programme National de Lutte contre le Paludisme</p>"
                + "</div>"

                + "<div style='background-color: #FEF3C7; border-left: 5px solid #F59E0B; padding: 16px 20px; margin: 0;'>"
                + "<table width='100%' border='0' cellspacing='0' cellpadding='0'><tr>"
                + "  <td valign='top' width='30' style='font-size: 22px; line-height: 1;'>⚠️</td>"
                + "  <td valign='top' style='padding-left: 10px;'>"
                + "    <strong style='color: #92400E; font-size: 15px; display: block; margin-bottom: 4px;'>Planification provisoire</strong>"
                + "    <span style='color: #78350F; font-size: 13px; line-height: 1.5;'>"
                + "      La <strong>planification des acteurs</strong> sur cette activité est "
                + "      <strong>provisoire</strong> et peut être modifiée jusqu'à la validation finale. "
                + "      Vous recevrez une notification en cas de changement."
                + "    </span>"
                + "  </td>"
                + "</tr></table>"
                + "</div>"

                + "<div style='padding: 30px;'>"
                + "<h2 style='color: #1B5E20; margin-top: 0; font-size: 20px;'>Termes de référence</h2>"
                + "<p style='color: #374151; line-height: 1.6;'>Bonjour Mesdames/Messieurs,</p>"
                + "<p style='color: #374151; line-height: 1.6;'>"
                + "Veuillez trouver ci-joint les termes de référence relatifs à "
                + "<strong>\"" + escapeHtml(titre) + "\"</strong>."
                + "</p>"

                + "<table width='100%' border='0' cellspacing='0' cellpadding='0' "
                + "       style='background: #F9FAFB; border-radius: 8px; padding: 16px; margin: 20px 0;'>"
                + "<tr><td style='padding: 6px 0; color: #6B7280; font-size: 13px; width: 120px;'>📅 Période</td>"
                + "    <td style='padding: 6px 0; color: #111827; font-size: 14px; font-weight: 600;'>"
                +        dateDebut + " au " + dateFin
                + "    </td></tr>"
                + "<tr><td style='padding: 6px 0; color: #6B7280; font-size: 13px;'>📍 Lieu</td>"
                + "    <td style='padding: 6px 0; color: #111827; font-size: 14px; font-weight: 600;'>"
                +        escapeHtml(lieu)
                + "    </td></tr>"
                + "</table>"

                + "<p style='color: #6B7280; font-size: 13px; line-height: 1.6; font-style: italic;'>"
                + "NB : la lettre d'information vous parviendra dès sa signature par l'autorité."
                + "</p>"

                + "<p style='color: #374151; line-height: 1.6; margin-top: 20px;'>Merci et bonne réception.</p>"
                + "<p style='color: #374151; line-height: 1.6;'>Cordialement,<br><strong>Le PNLP</strong></p>"

                + "<table width='100%' border='0' cellspacing='0' cellpadding='0' style='margin: 30px 0 10px 0;'>"
                + "  <tr><td align='center'>"
                + "    <table border='0' cellspacing='0' cellpadding='0'><tr>"
                + "      <td align='center' bgcolor='#2E7D32' style='border-radius: 8px;'>"
                + "        <a href='" + lienApp + "' target='_blank' "
                + "           style='font-size: 14px; font-family: Arial, sans-serif; color: #ffffff; "
                + "                  text-decoration: none; padding: 12px 24px; border-radius: 8px; "
                + "                  display: inline-block; font-weight: bold;'>"
                + "          Accéder à l'application"
                + "        </a>"
                + "      </td>"
                + "    </tr></table>"
                + "  </td></tr>"
                + "</table>"

                + "</div>"

                + "<div style='background: #F9FAFB; padding: 20px; text-align: center; border-top: 1px solid #E5E7EB;'>"
                + "<p style='color: #9CA3AF; font-size: 12px; margin: 0;'>© 2026 PNLP - Tous droits réservés</p>"
                + "</div>"

                + "</div></body></html>";
    }

    private String escapeHtml(String input) {
        if (input == null) return "";
        return input
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private String buildEmailOrdreMissionCorps(Activite activite) {
        String dateDebut = formatDate(activite.getDateDebut());
        String dateFin = formatDate(activite.getDateFin());
        String lieu = activite.getLieu() != null ? activite.getLieu() : "-";
        return "Bonjour Mesdames/Messieurs,\n\n"
                + "Veuillez trouver ci-joint votre ordre de mission pour l'activité \""
                + activite.getTitre() + "\" qui se tiendra du " + dateDebut
                + " au " + dateFin + " à " + lieu + ".\n\n"
                + (activite.getLettreInvitationPath() != null
                ? "La lettre d'invitation est également jointe.\n\n" : "")
                + "Merci et bonne réception.\n\nCordialement,\nLe PNLP";
    }

    private String buildEmailResetHtml(Utilisateur user, String resetLink) {
        return "<!DOCTYPE html>"
                + "<html><head><meta charset='UTF-8'></head>"
                + "<body style='font-family: Arial, sans-serif; background: #F3F4F6; padding: 20px; margin: 0;'>"
                + "<div style='max-width: 600px; margin: 0 auto; background: white; border-radius: 12px; overflow: hidden; box-shadow: 0 4px 12px rgba(0,0,0,0.1);'>"
                + "<div style='background-color: #1B5E20; padding: 30px; text-align: center;'>"
                + "<h1 style='color: white; margin: 0; font-size: 24px;'>PNLP Planning</h1>"
                + "<p style='color: #E8F5E9; margin: 8px 0 0 0; font-size: 14px;'>Programme National de Lutte contre le Paludisme</p>"
                + "</div>"
                + "<div style='padding: 30px;'>"
                + "<h2 style='color: #1B5E20; margin-top: 0;'>Réinitialisation de mot de passe</h2>"
                + "<p style='color: #374151; line-height: 1.6;'>Bonjour <strong>" + user.getUsername() + "</strong>,</p>"
                + "<p style='color: #374151; line-height: 1.6;'>Vous avez demandé la réinitialisation de votre mot de passe.</p>"
                + "<table width='100%' border='0' cellspacing='0' cellpadding='0' style='margin: 30px 0;'>"
                + "  <tr>"
                + "    <td align='center'>"
                + "      <table border='0' cellspacing='0' cellpadding='0'>"
                + "        <tr>"
                + "          <td align='center' bgcolor='#2E7D32' style='border-radius: 8px;'>"
                + "            <a href='" + resetLink + "' target='_blank' style='font-size: 16px; font-family: Arial, sans-serif; color: #ffffff; text-decoration: none; padding: 15px 30px; border-radius: 8px; border: 1px solid #2E7D32; display: inline-block; font-weight: bold;'>Réinitialiser mon mot de passe</a>"
                + "          </td>"
                + "        </tr>"
                + "      </table>"
                + "    </td>"
                + "  </tr>"
                + "</table>"
                + "<p style='color: #6B7280; font-size: 13px; line-height: 1.6; text-align: center;'>"
                + "Si le bouton ne fonctionne pas, copiez-collez ce lien dans votre navigateur :<br>"
                + "<a href='" + resetLink + "' style='color: #1B5E20; word-break: break-all;'>" + resetLink + "</a>"
                + "</p>"
                + "<p style='color: #6B7280; font-size: 13px; line-height: 1.6; margin-top: 20px;'>Ce lien est valide pendant <strong>30 minutes</strong>.</p>"
                + "</div>"
                + "<div style='background: #F9FAFB; padding: 20px; text-align: center; border-top: 1px solid #E5E7EB;'>"
                + "<p style='color: #9CA3AF; font-size: 12px; margin: 0;'>© 2026 PNLP - Tous droits réservés</p>"
                + "</div></div></body></html>";
    }
}
package tg.pnlp.planning.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tg.pnlp.planning.service.PlanningService;

@Component
@RequiredArgsConstructor
@Slf4j
public class AutoStatutScheduler {

    private final PlanningService planningService;

    /**
     * ✅ Cron quotidien (minuit 5 min) :
     *   1. Passe en EN_COURS les activités PLANIFIEE dont la date de début est atteinte.
     *   2. Passe en TERMINEE les activités EN_COURS dont la date de fin est atteinte.
     *   3. Notifie les planificateurs des activités PLANIFIEE avec OM manquant.
     */
    @Scheduled(cron = "0 5 0 * * *")
    public void autoStatutsQuotidiens() {
        log.info("🔄 Démarrage du cron auto-statuts (quotidien à 00:05)");

        // 0) PLANIFIEE → EN_COURS (NOUVEAU)
        try {
            int demarrees = planningService.autoPassageEnCours();
            log.info("▶️ {} activité(s) passée(s) en EN_COURS", demarrees);
        } catch (Exception e) {
            log.error("❌ Erreur auto-démarrage: {}", e.getMessage(), e);
        }

        // 1) EN_COURS → TERMINEE
        try {
            int terminees = planningService.autoPassageEnTerminee();
            log.info("✅ {} activité(s) passée(s) en TERMINEE", terminees);
        } catch (Exception e) {
            log.error("❌ Erreur auto-terminaison: {}", e.getMessage(), e);
        }

        // 2) Notifier OM manquants aux planificateurs
        try {
            int notifs = planningService.notifierOmManquants();
            log.info("📧 {} notification(s) envoyée(s) pour OM manquants", notifs);
        } catch (Exception e) {
            log.error("❌ Erreur notification OM manquants: {}", e.getMessage(), e);
        }

        log.info("✅ Cron auto-statuts terminé");
    }
}
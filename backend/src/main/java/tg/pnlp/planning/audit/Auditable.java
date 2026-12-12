package tg.pnlp.planning.audit;

import tg.pnlp.planning.entity.AuditLog;

import java.lang.annotation.*;

/**
 * ✅ Annotation à placer sur les méthodes de service à auditer.
 * L'aspect {@link AuditAspect} intercepte les appels et écrit dans audit_logs.
 *
 * Exemple :
 * <pre>
 *   {@literal @}Auditable(action = Action.CREATION, entite = Entite.AGENT, libelle = "Création agent")
 *   public AgentDTO createAgent(AgentDTO dto) { ... }
 * </pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Auditable {

    /** Action réalisée (CREATION, MODIFICATION, etc.) */
    AuditLog.Action action();

    /** Entité cible (AGENT, ACTIVITE, etc.) */
    AuditLog.Entite entite();

    /** Libellé lisible pour ce type d'action (ex: "Création agent") */
    String libelle() default "";

    /**
     * SpEL pour extraire l'ID de l'entité depuis les arguments de la méthode.
     * Exemple : "#id" pour extraire le paramètre "id".
     * Laisser vide si non pertinent.
     */
    String idSpel() default "";

    /**
     * SpEL pour extraire le libellé de l'entité depuis les arguments ou le résultat.
     * Exemple : "#result.titre" pour extraire le titre du DTO retourné.
     * Laisser vide si non pertinent.
     */
    String libelleSpel() default "";
}
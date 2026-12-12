package tg.pnlp.planning.audit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import tg.pnlp.planning.entity.AuditLog;
import tg.pnlp.planning.service.AuditService;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * ✅ Aspect central qui intercepte toutes les méthodes annotées {@link Auditable}.
 * Écrit dans audit_logs après succès OU échec, sans jamais bloquer le métier.
 */
@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditAspect {

    private final AuditService auditService;

    private static final ExpressionParser SPEL_PARSER = new SpelExpressionParser();
    private static final ParameterNameDiscoverer PARAM_DISCOVERER =
            new DefaultParameterNameDiscoverer();

    @Around("@annotation(auditable)")
    public Object autour(ProceedingJoinPoint pjp, Auditable auditable) throws Throwable {
        Object resultat;
        try {
            resultat = pjp.proceed();
        } catch (Throwable ex) {
            // Log d'échec puis re-throw pour ne pas masquer l'erreur métier
            try {
                logguer(pjp, auditable, null, ex);
            } catch (Exception e) {
                log.error("Erreur annexe dans AuditAspect (échec)", e);
            }
            throw ex;
        }

        // Log de succès
        try {
            logguer(pjp, auditable, resultat, null);
        } catch (Exception e) {
            log.error("Erreur annexe dans AuditAspect (succès)", e);
        }

        return resultat;
    }

    private void logguer(ProceedingJoinPoint pjp, Auditable auditable,
                         Object resultat, Throwable exception) {

        MethodSignature signature = (MethodSignature) pjp.getSignature();
        Method method = signature.getMethod();
        Object[] args = pjp.getArgs();

        // Contexte SpEL pour évaluer les expressions
        MethodBasedEvaluationContext ctx = new MethodBasedEvaluationContext(
                null, method, args, PARAM_DISCOVERER);
        if (resultat != null) {
            ctx.setVariable("result", resultat);
        }

        // Extraction de l'ID
        String entiteId = evalSpel(auditable.idSpel(), ctx);

        // Extraction du libellé
        String libelle = evalSpel(auditable.libelleSpel(), ctx);
        if (libelle == null || libelle.isBlank()) {
            libelle = auditable.libelle();
        }

        // Détails JSON
        Map<String, Object> details = new HashMap<>();
        details.put("methode", method.getDeclaringClass().getSimpleName() + "." + method.getName());
        details.put("succes", exception == null);
        if (exception != null) {
            details.put("erreurType", exception.getClass().getSimpleName());
            details.put("erreurMessage", exception.getMessage());
        }

        // Snapshot des arguments (uniquement les types simples + UUID/String)
        details.put("args", extraireArgs(args));

        // Snapshot du résultat (uniquement ID si présent)
        if (resultat != null) {
            details.put("resultatType", resultat.getClass().getSimpleName());
        }

        auditService.log(auditable.action(), auditable.entite(),
                entiteId, libelle, details);
    }

    private String evalSpel(String expression, MethodBasedEvaluationContext ctx) {
        if (expression == null || expression.isBlank()) return null;
        try {
            Expression exp = SPEL_PARSER.parseExpression(expression);
            Object value = exp.getValue(ctx);
            return value != null ? String.valueOf(value) : null;
        } catch (Exception e) {
            log.warn("SpEL invalide '{}': {}", expression, e.getMessage());
            return null;
        }
    }

    private Map<String, Object> extraireArgs(Object[] args) {
        Map<String, Object> map = new HashMap<>();
        if (args == null) return map;
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg == null) {
                map.put("arg" + i, null);
            } else if (arg instanceof String || arg instanceof Number
                    || arg instanceof Boolean || arg instanceof java.util.UUID) {
                map.put("arg" + i, arg);
            } else {
                // Pour les DTO/entités, on garde juste le type (pas de fuite de données)
                map.put("arg" + i, arg.getClass().getSimpleName());
            }
        }
        return map;
    }
}
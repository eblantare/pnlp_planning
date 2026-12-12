package tg.pnlp.planning.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tg.pnlp.planning.entity.AuditLog;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    /**
     * Recherche paginée avec filtres optionnels.
     * ✅ Native query PostgreSQL pour caster explicitement les paramètres
     *    et éviter l'erreur "function lower(bytea) does not exist".
     */
    @Query(value = """
            SELECT a.*
            FROM audit_logs a
            WHERE (CAST(:utilisateurId AS uuid) IS NULL OR a.utilisateur_id = CAST(:utilisateurId AS uuid))
              AND (CAST(:action AS varchar) IS NULL OR a.action = CAST(:action AS varchar))
              AND (CAST(:entite AS varchar) IS NULL OR a.entite = CAST(:entite AS varchar))
              AND (CAST(:dateDebut AS timestamp) IS NULL OR a.date_action >= CAST(:dateDebut AS timestamp))
              AND (CAST(:dateFin AS timestamp) IS NULL OR a.date_action <= CAST(:dateFin AS timestamp))
              AND (
                    CAST(:search AS text) IS NULL
                    OR LOWER(a.entite_libelle) LIKE LOWER('%' || CAST(:search AS text) || '%')
                    OR LOWER(a.utilisateur_username) LIKE LOWER('%' || CAST(:search AS text) || '%')
                  )
            ORDER BY a.date_action DESC
            """,
            countQuery = """
            SELECT COUNT(*)
            FROM audit_logs a
            WHERE (CAST(:utilisateurId AS uuid) IS NULL OR a.utilisateur_id = CAST(:utilisateurId AS uuid))
              AND (CAST(:action AS varchar) IS NULL OR a.action = CAST(:action AS varchar))
              AND (CAST(:entite AS varchar) IS NULL OR a.entite = CAST(:entite AS varchar))
              AND (CAST(:dateDebut AS timestamp) IS NULL OR a.date_action >= CAST(:dateDebut AS timestamp))
              AND (CAST(:dateFin AS timestamp) IS NULL OR a.date_action <= CAST(:dateFin AS timestamp))
              AND (
                    CAST(:search AS text) IS NULL
                    OR LOWER(a.entite_libelle) LIKE LOWER('%' || CAST(:search AS text) || '%')
                    OR LOWER(a.utilisateur_username) LIKE LOWER('%' || CAST(:search AS text) || '%')
                  )
            """,
            nativeQuery = true)
    Page<AuditLog> search(
            @Param("utilisateurId") UUID utilisateurId,
            @Param("action") String action,
            @Param("entite") String entite,
            @Param("dateDebut") LocalDateTime dateDebut,
            @Param("dateFin") LocalDateTime dateFin,
            @Param("search") String search,
            Pageable pageable
    );

    long countByDateActionAfter(LocalDateTime date);

    @Modifying
    @Query("DELETE FROM AuditLog a WHERE a.dateAction < :limite")
    int deleteOlderThan(@Param("limite") LocalDateTime limite);

    @Query("SELECT DISTINCT a.action FROM AuditLog a ORDER BY a.action")
    List<AuditLog.Action> findDistinctActions();

    @Query("SELECT DISTINCT a.entite FROM AuditLog a ORDER BY a.entite")
    List<AuditLog.Entite> findDistinctEntites();
}
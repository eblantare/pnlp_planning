package tg.pnlp.planning.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tg.pnlp.planning.entity.Activite;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface ActiviteRepository extends JpaRepository<Activite, UUID> {

    /**
     * ✅ Récupère les activités de la période.
     * Inclut :
     * - Les activités dont les dates chevauchent le mois.
     * - Les activités en BROUILLON (même sans dates) -> pour le graphique de répartition.
     * - Les activités en attente de validation ou renvoyées (même hors période).
     */
    @Query("""
    SELECT DISTINCT a FROM Activite a
    WHERE
        (a.dateDebut IS NOT NULL AND a.dateFin IS NOT NULL AND (
            (a.dateDebut BETWEEN :debut AND :fin)
            OR (a.dateFin BETWEEN :debut AND :fin)
            OR (a.dateDebut <= :debut AND a.dateFin >= :fin)
        ))
        OR (a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.BROUILLON)
        OR (a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.EN_ATTENTE_VALIDATION)
        OR (a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.RENVOYE_POUR_CORRECTION)
    ORDER BY a.dateDebut ASC NULLS LAST
""")
    List<Activite> findByPeriode(@Param("debut") LocalDate debut, @Param("fin") LocalDate fin);

    /**
     * ✅ Même requête que findByPeriode, mais avec les affectations et agents chargés (FETCH).
     */
    @Query("""
        SELECT DISTINCT a FROM Activite a
        LEFT JOIN FETCH a.affectations aff
        LEFT JOIN FETCH aff.agent
        WHERE
            (a.dateDebut IS NOT NULL AND a.dateFin IS NOT NULL AND (
                (a.dateDebut BETWEEN :debut AND :fin)
                OR (a.dateFin BETWEEN :debut AND :fin)
                OR (a.dateDebut <= :debut AND a.dateFin >= :fin)
            ))
            OR (a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.BROUILLON)
            OR (a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.EN_ATTENTE_VALIDATION)
            OR (a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.RENVOYE_POUR_CORRECTION)
        ORDER BY a.dateDebut ASC NULLS LAST
    """)
    List<Activite> findByPeriodeWithAffectations(@Param("debut") LocalDate debut,
                                                 @Param("fin") LocalDate fin);

    @Query("SELECT a FROM Activite a ORDER BY a.dateDebut ASC NULLS LAST, a.createdAt DESC")
    List<Activite> findAllOrdered();

    @Query("SELECT a FROM Activite a WHERE a.dateDebut IS NULL")
    List<Activite> findBrouillonsSansDates();

    @Query("""
        SELECT DISTINCT a FROM Activite a
        LEFT JOIN FETCH a.affectations aff
        LEFT JOIN FETCH aff.agent
        WHERE a.dateDebut <= :fin AND a.dateFin >= :debut
          AND aff.agent.id = :agentId
    """)
    List<Activite> findByPeriodeWithAffectationsAndAgent(
            @Param("debut") LocalDate debut,
            @Param("fin") LocalDate fin,
            @Param("agentId") UUID agentId);

    @Query("""
        SELECT DISTINCT a FROM Activite a
        JOIN FETCH a.affectations aff
        WHERE a.auProgramme = true
          AND a.statut <> tg.pnlp.planning.entity.Activite$StatutActivite.TERMINEE
          AND a.statut <> tg.pnlp.planning.entity.Activite$StatutActivite.ANNULEE
          AND a.dateDebut IS NOT NULL
          AND a.dateFin IS NOT NULL
          AND a.dateDebut <= :fin
          AND a.dateFin >= :debut
          AND aff.agent.id IN :agentIds
    """)
    List<Activite> findActivitesProgrammeChevauchantesPourAgents(
            @Param("debut") LocalDate debut,
            @Param("fin") LocalDate fin,
            @Param("agentIds") List<UUID> agentIds);

    @Query("""
        SELECT DISTINCT a FROM Activite a
        LEFT JOIN FETCH a.affectations aff
        LEFT JOIN FETCH aff.agent
        WHERE a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.EN_ATTENTE_VALIDATION
          AND a.niveauValidationActuel = :niveau
        ORDER BY a.createdAt ASC
    """)
    List<Activite> findByStatutEnAttenteAndNiveau(@Param("niveau") Integer niveau);

    long countByStatutAndNiveauValidationActuel(Activite.StatutActivite statut, Integer niveau);

    @Query("""
    SELECT DISTINCT a FROM Activite a
    LEFT JOIN FETCH a.affectations aff
    LEFT JOIN FETCH aff.agent
    WHERE a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.EN_ATTENTE_VALIDATION
    ORDER BY a.createdAt ASC
""")
    List<Activite> findAllEnAttenteValidation();

    long countByStatut(Activite.StatutActivite statut);

    List<Activite> findAllByStatutAndDateFinBefore(Activite.StatutActivite statut, LocalDate date);

    @Query("SELECT a FROM Activite a " +
            "WHERE a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.PLANIFIEE " +
            "AND a.auProgramme = false " +
            "AND a.dateDebut <= :today " +
            "AND (a.ordreMissionPath IS NULL OR a.ordreMissionConforme = false)")
    List<Activite> findPlanifieesSansOmConformeAvantDate(@Param("today") LocalDate today);
    /**
     * ✅ NOUVEAU : Activités PLANIFIEE dont la date de début est atteinte (ou dépassée)
     * ET qui ne sont pas au programme.
     */
    @Query("SELECT a FROM Activite a " +
            "WHERE a.statut = tg.pnlp.planning.entity.Activite$StatutActivite.PLANIFIEE " +
            "AND a.auProgramme = false " +
            "AND a.dateDebut <= :today")
    List<Activite> findPlanifieesQuiDoiventDemarrer(@Param("today") LocalDate today);
}
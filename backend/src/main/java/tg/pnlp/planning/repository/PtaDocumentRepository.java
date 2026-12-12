package tg.pnlp.planning.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tg.pnlp.planning.entity.PtaDocument;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface PtaDocumentRepository extends JpaRepository<PtaDocument, UUID> {

    List<PtaDocument> findAllByOrderByNumeroOrdreDesc();

    @Query("SELECT p FROM PtaDocument p " +
            "WHERE (:debut IS NULL OR p.dateDocument >= :debut) " +
            "AND (:fin IS NULL OR p.dateDocument <= :fin) " +
            "ORDER BY p.numeroOrdre DESC")
    List<PtaDocument> findByDateRange(@Param("debut") LocalDate debut,
                                      @Param("fin") LocalDate fin);

    @Query("SELECT COALESCE(MAX(p.numeroOrdre), 0) FROM PtaDocument p")
    Integer findMaxNumeroOrdre();
}

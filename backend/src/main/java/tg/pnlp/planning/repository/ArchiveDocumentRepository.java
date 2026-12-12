package tg.pnlp.planning.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tg.pnlp.planning.entity.ArchiveDocument;

import java.util.List;

@Repository
public interface ArchiveDocumentRepository extends JpaRepository<ArchiveDocument, java.util.UUID> {

    List<ArchiveDocument> findAllByOrderByDateArchivageDesc();

    List<ArchiveDocument> findByTypeDocumentOrderByDateArchivageDesc(ArchiveDocument.TypeDocument type);
}
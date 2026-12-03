package vn.rikkei.libra.loan;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoanRepository extends JpaRepository<Loan, Long> {

    List<Loan> findByReaderEmailOrderByDueDateAscIdAsc(String readerEmail);

    /** Case-insensitive, sorted by dueDate then id. */
    List<Loan> findByReaderEmailIgnoreCaseOrderByDueDateAscIdAsc(String readerEmail);

    /** select ... for update: serialises concurrent return/renew of the same loan. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Loan l where l.id = :id")
    Optional<Loan> findByIdForUpdate(@Param("id") Long id);
}
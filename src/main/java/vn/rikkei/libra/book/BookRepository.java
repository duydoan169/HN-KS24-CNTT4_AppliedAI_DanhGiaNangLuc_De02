package vn.rikkei.libra.book;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookRepository extends JpaRepository<Book, Long> {

    /** genre, keyword null nghĩa là không lọc. */
    @Query("select b from Book b where (:genre is null or b.genre = :genre) "
            + "and (:kw is null or b.title like concat('%', :kw, '%'))")
    Page<Book> search(@Param("genre") String genre, @Param("kw") String keyword, Pageable pageable);

    List<Book> findByAvailableCopiesGreaterThanOrderByIdAsc(int min);

    /** select ... for update: other transactions wait until this one finishes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Book b where b.id = :id")
    Optional<Book> findByIdForUpdate(@Param("id") Long id);
}
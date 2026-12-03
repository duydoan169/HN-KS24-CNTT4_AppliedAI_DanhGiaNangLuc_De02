package vn.rikkei.libra.loan;

import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.libra.book.Book;
import vn.rikkei.libra.book.BookRepository;
import vn.rikkei.libra.common.BadRequestException;
import vn.rikkei.libra.common.BusinessException;
import vn.rikkei.libra.common.ResourceNotFoundException;

@Service
@Transactional
public class LoanService {

    /** Mỗi lượt mượn được giữ sách 14 ngày. */
    public static final int LOAN_DAYS = 14;
    /** Mỗi lần gia hạn thêm 7 ngày, tối đa 2 lần. */
    public static final int RENEW_DAYS = 7;
    public static final int MAX_RENEWALS = 2;

    private final LoanRepository loanRepository;
    private final BookRepository bookRepository;

    public LoanService(LoanRepository loanRepository, BookRepository bookRepository) {
        this.loanRepository = loanRepository;
        this.bookRepository = bookRepository;
    }

    public LoanResponse borrow(CreateLoanRequest req) {
        Book book = bookRepository.findByIdForUpdate(req.bookId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sách id=" + req.bookId()));
        if (book.getAvailableCopies() <= 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "NO_COPY_AVAILABLE", "Sách đã được mượn hết");
        }
        book.setAvailableCopies(book.getAvailableCopies() - 1);
        Loan loan = new Loan();
        loan.setBook(book);
        loan.setReaderEmail(req.readerEmail().trim().toLowerCase());
        LocalDate today = LocalDate.now();
        loan.setBorrowedAt(today);
        loan.setDueDate(today.plusDays(LOAN_DAYS)); // B2: trước đây là plusWeeks
        return LoanResponse.from(loanRepository.save(loan));
    }

    public LoanResponse returnBook(Long loanId) {
        Loan loan = loanRepository.findByIdForUpdate(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt mượn id=" + loanId));
        if (loan.getReturnedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "ALREADY_RETURNED", "Lượt mượn này đã trả sách");
        }
        loan.setReturnedAt(LocalDate.now());
        // lock the book row too, so a concurrent borrow/return of the same book cannot overwrite the count
        Long bookId = loan.getBook().getId();
        Book book = bookRepository.findByIdForUpdate(bookId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sách id=" + bookId));
        book.setAvailableCopies(book.getAvailableCopies() + 1);
        return LoanResponse.from(loan);
    }

    /** Gia hạn: kiểm tra theo thứ tự 404 -> ALREADY_RETURNED -> OVERDUE -> RENEW_LIMIT. */
    public LoanResponse renew(Long loanId) {
        Loan loan = loanRepository.findByIdForUpdate(loanId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt mượn id=" + loanId));
        if (loan.getReturnedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "ALREADY_RETURNED", "Lượt mượn này đã trả sách");
        }
        // Hạn trả đúng hôm nay vẫn được gia hạn; chỉ chặn khi dueDate < hôm nay.
        if (loan.getDueDate().isBefore(LocalDate.now())) {
            throw new BusinessException(HttpStatus.CONFLICT, "OVERDUE", "Lượt mượn đã quá hạn, không thể gia hạn");
        }
        int count = loan.getRenewCount() == null ? 0 : loan.getRenewCount();
        if (count >= MAX_RENEWALS) {
            throw new BusinessException(HttpStatus.CONFLICT, "RENEW_LIMIT", "Đã gia hạn tối đa " + MAX_RENEWALS + " lần");
        }
        loan.setDueDate(loan.getDueDate().plusDays(RENEW_DAYS));
        loan.setRenewCount(count + 1);
        return LoanResponse.from(loan);
    }

    @Transactional(readOnly = true)
    public List<ReaderLoanResponse> listByReader(String email, String status) {
        LoanStatus filter = parseStatus(status); // kiểm tra trước khi truy vấn
        LocalDate today = LocalDate.now();
        return loanRepository.findByReaderEmailIgnoreCaseOrderByDueDateAscIdAsc(email.trim()).stream()
                .map(l -> ReaderLoanResponse.from(l, today))
                .filter(r -> filter == null || r.status() == filter)
                .toList();
    }

    /** null = không lọc; chỉ nhận đúng ACTIVE, OVERDUE, RETURNED, giá trị khác: 400. */
    private LoanStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return LoanStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("status phải là ACTIVE, OVERDUE hoặc RETURNED");
        }
    }
}
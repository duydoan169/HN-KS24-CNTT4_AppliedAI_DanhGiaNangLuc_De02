package vn.rikkei.libra.loan;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public record ReaderLoanResponse(Long id, Long bookId, String bookTitle,
                                 LocalDate borrowedAt, LocalDate dueDate, LocalDate returnedAt,
                                 Integer renewCount, LoanStatus status, int overdueDays, long lateFee) {

    /** Phí trễ hạn mỗi ngày (đồng). */
    public static final long FEE_PER_DAY = 5000;

    /** Gọi trong transaction vì book là LAZY. */
    public static ReaderLoanResponse from(Loan l, LocalDate today) {
        LoanStatus status = statusOf(l, today);
        int overdueDays = switch (status) {
            case OVERDUE -> (int) ChronoUnit.DAYS.between(l.getDueDate(), today);
            case RETURNED -> (int) Math.max(0, ChronoUnit.DAYS.between(l.getDueDate(), l.getReturnedAt()));
            case ACTIVE -> 0;
        };
        return new ReaderLoanResponse(l.getId(), l.getBook().getId(), l.getBook().getTitle(),
                l.getBorrowedAt(), l.getDueDate(), l.getReturnedAt(), l.getRenewCount(),
                status, overdueDays, overdueDays * FEE_PER_DAY);
    }

    public static LoanStatus statusOf(Loan l, LocalDate today) {
        if (l.getReturnedAt() != null) {
            return LoanStatus.RETURNED;
        }
        return l.getDueDate().isBefore(today) ? LoanStatus.OVERDUE : LoanStatus.ACTIVE;
    }
}
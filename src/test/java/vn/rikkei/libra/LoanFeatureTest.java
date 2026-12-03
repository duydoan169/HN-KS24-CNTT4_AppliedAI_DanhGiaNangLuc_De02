package vn.rikkei.libra;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.libra.book.Book;
import vn.rikkei.libra.book.BookRepository;
import vn.rikkei.libra.loan.Loan;
import vn.rikkei.libra.loan.LoanRepository;

/** Test cho B1-B3 và tính năng Mục 4.2. @Transactional: mỗi test tự rollback. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoanFeatureTest {

    private static final String READER = "test.reader@example.com";

    @Autowired private MockMvc mvc;
    @Autowired private LoanRepository loanRepository;
    @Autowired private BookRepository bookRepository;

    private Loan newLoan(LocalDate dueDate, LocalDate returnedAt, int renewCount) {
        Book book = bookRepository.findAll().get(0);
        Loan l = new Loan();
        l.setBook(book);
        l.setReaderEmail(READER);
        l.setBorrowedAt(dueDate.minusDays(14));
        l.setDueDate(dueDate);
        l.setReturnedAt(returnedAt);
        l.setRenewCount(renewCount);
        return loanRepository.saveAndFlush(l);
    }

    // ---------- B1 ----------
    @Test
    void timKiemTheoTenSachVaTacGiaKhongPhanBietHoaThuong() throws Exception {
        mvc.perform(get("/api/books").param("keyword", "HOLMES"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..title", hasItem("Sherlock Holmes Toàn Tập")));
        mvc.perform(get("/api/books").param("keyword", "hawking"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$..author", hasItem("Stephen Hawking")));
    }

    // ---------- B2 + B3 ----------
    @Test
    void muonSachHanTra14NgayVaTraSachTangLaiSoBan() throws Exception {
        Book book = bookRepository.findByAvailableCopiesGreaterThanOrderByIdAsc(0).get(0);
        int before = book.getAvailableCopies();

        String body = "{\"bookId\":" + book.getId() + ",\"readerEmail\":\"" + READER + "\"}";
        String json = mvc.perform(post("/api/loans").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dueDate").value(LocalDate.now().plusDays(14).toString()))
                .andReturn().getResponse().getContentAsString();
        long loanId = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json).get("id").asLong();
        org.junit.jupiter.api.Assertions.assertEquals(before - 1, book.getAvailableCopies());

        mvc.perform(post("/api/loans/{id}/return", loanId)).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(before, book.getAvailableCopies());
    }

    // ---------- Gia hạn ----------
    @Test
    void giaHanCongBayNgayVaTangRenewCount() throws Exception {
        Loan l = newLoan(LocalDate.now().plusDays(3), null, 0);
        mvc.perform(post("/api/loans/{id}/renew", l.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value(LocalDate.now().plusDays(10).toString()))
                .andExpect(jsonPath("$.renewCount").value(1));
    }

    @Test
    void hanTraDungHomNayVanGiaHanDuocVaLanThuBaBiChan() throws Exception {
        Loan l = newLoan(LocalDate.now(), null, 0);
        mvc.perform(post("/api/loans/{id}/renew", l.getId())).andExpect(status().isOk());
        mvc.perform(post("/api/loans/{id}/renew", l.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.renewCount").value(2));
        mvc.perform(post("/api/loans/{id}/renew", l.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("RENEW_LIMIT"));
    }

    @Test
    void giaHanBaoLoiDungMa() throws Exception {
        mvc.perform(post("/api/loans/{id}/renew", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        Loan returned = newLoan(LocalDate.now().plusDays(2), LocalDate.now(), 0);
        mvc.perform(post("/api/loans/{id}/renew", returned.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ALREADY_RETURNED"));

        Loan overdue = newLoan(LocalDate.now().minusDays(1), null, 0);
        mvc.perform(post("/api/loans/{id}/renew", overdue.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("OVERDUE"));
    }

    // ---------- Lượt mượn của bạn đọc ----------
    @Test
    void luotMuonCuaBanDocDungThuTuStatusVaPhiTreHan() throws Exception {
        LocalDate today = LocalDate.now();
        newLoan(today.plusDays(5), today.minusDays(1), 0);   // trả sớm
        newLoan(today, null, 0);                              // hạn hôm nay -> ACTIVE
        newLoan(today.minusDays(3), null, 0);                 // quá hạn 3 ngày
        newLoan(today.minusDays(10), today.minusDays(8), 0);  // trả muộn 2 ngày

        mvc.perform(get("/api/readers/{email}/loans", READER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].status").value("RETURNED"))
                .andExpect(jsonPath("$[0].overdueDays").value(2))
                .andExpect(jsonPath("$[0].lateFee").value(10000))
                .andExpect(jsonPath("$[1].status").value("OVERDUE"))
                .andExpect(jsonPath("$[1].overdueDays").value(3))
                .andExpect(jsonPath("$[1].lateFee").value(15000))
                .andExpect(jsonPath("$[2].status").value("ACTIVE"))
                .andExpect(jsonPath("$[2].overdueDays").value(0))
                .andExpect(jsonPath("$[2].lateFee").value(0))
                .andExpect(jsonPath("$[3].status").value("RETURNED"))
                .andExpect(jsonPath("$[3].overdueDays").value(0));
    }

    @Test
    void locTheoStatusStatusLaVaBanDocChuaMuon() throws Exception {
        newLoan(LocalDate.now().minusDays(3), null, 0);
        newLoan(LocalDate.now().plusDays(3), null, 0);

        mvc.perform(get("/api/readers/{email}/loans", READER).param("status", "OVERDUE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("OVERDUE"));

        mvc.perform(get("/api/readers/{email}/loans", READER).param("status", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/readers/{email}/loans", "nobody@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void statusRongHoacChiCoKhoangTrangNghiaLaKhongLoc() throws Exception {
        newLoan(LocalDate.now().minusDays(3), null, 0);
        newLoan(LocalDate.now().plusDays(3), null, 0);

        mvc.perform(get("/api/readers/{email}/loans", READER).param("status", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/readers/{email}/loans", READER).param("status", "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }
}
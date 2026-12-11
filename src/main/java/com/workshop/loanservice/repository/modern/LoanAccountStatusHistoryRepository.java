package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.LoanAccountStatusHistory;
import com.workshop.loanservice.entity.modern.StatusEventType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface LoanAccountStatusHistoryRepository extends JpaRepository<LoanAccountStatusHistory, Long> {

    List<LoanAccountStatusHistory> findByLoanAccountIdOrderByIdAsc(Long loanAccountId);

    @Query("select count(la) from LoanAccount la where not exists ("
            + "select h from LoanAccountStatusHistory h where h.loanAccount = la and h.eventType = :eventType)")
    long countLoanAccountsWithoutEvent(StatusEventType eventType);
}

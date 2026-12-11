package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LegacyLoanProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/* Deprecated after the modern cutover; kept deployed and readable for instant rollback (app.datasource.mode=legacy). Do not remove. */
@Deprecated(since = "modern-cutover")
@Repository
public interface LegacyLoanProductRepository extends JpaRepository<LegacyLoanProduct, String> {
}

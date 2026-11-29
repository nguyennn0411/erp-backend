package com.company.erp.modules.shopify.repository;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.shopify.domain.OAuthState;

public interface OAuthStateRepository extends JpaRepository<OAuthState, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from OAuthState s where s.stateHash = :hash")
    Optional<OAuthState> lockByHash(@Param("hash") String hash);
}

package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.AccountIdentity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface AccountIdentityRepository extends JpaRepository<AccountIdentity, Long> {

    Optional<AccountIdentity> findByProviderAndProviderUserId(String provider, String providerUserId);

    Optional<AccountIdentity> findByAccountIdAndProvider(Long accountId, String provider);

    boolean existsByAccountIdAndProvider(Long accountId, String provider);
}

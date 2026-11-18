package com.kiemjob.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
    name = "account_identities",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_identity_provider_user", columnNames = {"provider", "provider_userid"})
    },
    indexes = {
        @Index(name = "idx_account_identities_accountid", columnList = "accountid")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class AccountIdentity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "accountid", nullable = false)
    private Long accountId;

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @Column(name = "provider_userid", nullable = false, length = 255)
    private String providerUserId;

    public AccountIdentity(Long accountId, String provider, String providerUserId) {
        this.accountId = accountId;
        this.provider = provider;
        this.providerUserId = providerUserId;
    }
}

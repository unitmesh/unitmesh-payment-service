package io.unitmesh.payment.minting;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MintingPolicyRepository extends JpaRepository<MintingPolicy, String> {

    @Query("""
            SELECT p FROM MintingPolicy p
            WHERE p.status = 'ACTIVE'
              AND (
                    p.scope = 'PLATFORM'
                 OR (p.scope = 'CURRENCY' AND p.currencyId = :currencyId)
                 OR (p.scope = 'USER' AND p.userId = :userId AND (p.currencyId IS NULL OR p.currencyId = :currencyId))
              )
            """)
    List<MintingPolicy> findApplicableActivePolicies(@Param("userId") String userId, @Param("currencyId") String currencyId);

    List<MintingPolicy> findAllByOrderByCreatedAtDesc();
}

package io.unitmesh.payment.concurrency;

import io.unitmesh.payment.account.AccountBalance;
import io.unitmesh.payment.account.AccountBalanceRepository;
import io.unitmesh.payment.account.AccountDtos;
import io.unitmesh.payment.account.AccountService;
import io.unitmesh.payment.integration.AbstractIntegrationTest;
import io.unitmesh.payment.ledger.LedgerEntryRepository;
import io.unitmesh.payment.ledger.LedgerTransactionRepository;
import io.unitmesh.payment.minting.MintDtos;
import io.unitmesh.payment.minting.MintingService;
import io.unitmesh.payment.security.UnitMeshPrincipal;
import io.unitmesh.payment.shared.exception.ErrorCode;
import io.unitmesh.payment.shared.exception.UnitMeshException;
import io.unitmesh.payment.transfer.TransferDtos;
import io.unitmesh.payment.transfer.TransferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

class LedgerConcurrencyTest extends AbstractIntegrationTest {

    @Autowired
    private AccountService accountService;

    @Autowired
    private MintingService mintingService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private AccountBalanceRepository accountBalanceRepository;

    @Autowired
    private LedgerTransactionRepository transactionRepository;

    @Autowired
    private LedgerEntryRepository entryRepository;

    private UnitMeshPrincipal userPrincipal(String userId) {
        return new UnitMeshPrincipal(
                UnitMeshPrincipal.TokenType.USER,
                userId,
                "user_" + userId.substring(0, 6),
                userId + "@unitmesh.test",
                null, null, null, null,
                Set.of("USER"), Set.of(), true, "ACTIVE"
        );
    }

    @Test
    void twoSimultaneousTransfersNeverOverspend() throws Exception {
        UnitMeshPrincipal alice = userPrincipal(UUID.randomUUID().toString());
        UnitMeshPrincipal bob = userPrincipal(UUID.randomUUID().toString());

        AccountDtos.AccountResponse aliceAcc = accountService.createAccount(alice, new AccountDtos.CreateAccountRequest("HTS", "Alice"));
        AccountDtos.AccountResponse bobAcc = accountService.createAccount(bob, new AccountDtos.CreateAccountRequest("HTS", "Bob"));

        mintingService.mint(alice, new MintDtos.MintRequest(aliceAcc.id(), "100.00", "Seed"), "conc-seed-" + UUID.randomUUID());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger insufficientErrors = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        Runnable task = () -> {
            ready.countDown();
            try {
                start.await();
                transferService.transfer(
                        alice,
                        new TransferDtos.TransferRequest(aliceAcc.id(), bobAcc.accountNumber(), null, null, "80.00", "HTS", "Race transfer"),
                        "race-" + UUID.randomUUID()
                );
                successes.incrementAndGet();
            } catch (UnitMeshException ex) {
                if (ex.getErrorCode() == ErrorCode.INSUFFICIENT_BALANCE) {
                    insufficientErrors.incrementAndGet();
                } else {
                    unexpected.add(ex);
                }
            } catch (Throwable t) {
                unexpected.add(t);
            }
        };

        Future<?> f1 = pool.submit(task);
        Future<?> f2 = pool.submit(task);
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        f1.get(30, TimeUnit.SECONDS);
        f2.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(unexpected).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(insufficientErrors.get()).isEqualTo(1);

        AccountBalance aliceBal = accountBalanceRepository.findById(aliceAcc.id()).orElseThrow();
        AccountBalance bobBal = accountBalanceRepository.findById(bobAcc.id()).orElseThrow();
        assertThat(aliceBal.getAvailableBalance()).isEqualByComparingTo("20.00");
        assertThat(bobBal.getAvailableBalance()).isEqualByComparingTo("80.00");
        assertThat(entryRepository.computeUserAccountBalance(aliceAcc.id())).isEqualByComparingTo("20.00");
        assertThat(entryRepository.computeUserAccountBalance(bobAcc.id())).isEqualByComparingTo("80.00");
        assertEntireLedgerBalanced();
    }

    @Test
    void concurrentDuplicateIdempotencyKeyProducesExactlyOnePosting() throws Exception {
        UnitMeshPrincipal alice = userPrincipal(UUID.randomUUID().toString());
        UnitMeshPrincipal bob = userPrincipal(UUID.randomUUID().toString());

        AccountDtos.AccountResponse aliceAcc = accountService.createAccount(alice, new AccountDtos.CreateAccountRequest("HTS", "Alice"));
        AccountDtos.AccountResponse bobAcc = accountService.createAccount(bob, new AccountDtos.CreateAccountRequest("HTS", "Bob"));

        mintingService.mint(alice, new MintDtos.MintRequest(aliceAcc.id(), "500.00", "Seed"), "idem-seed-" + UUID.randomUUID());

        int threads = 8;
        String sharedIdemKey = "shared-idem-" + UUID.randomUUID();
        TransferDtos.TransferRequest req = new TransferDtos.TransferRequest(
                aliceAcc.id(), bobAcc.accountNumber(), null, null, "100.00", "HTS", "Duplicate click");

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        Set<String> returnedReferences = ConcurrentHashMap.newKeySet();
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    TransferDtos.TransferResponse res = transferService.transfer(alice, req, sharedIdemKey);
                    returnedReferences.add(res.reference());
                } catch (Throwable t) {
                    errors.add(t);
                }
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(errors).isEmpty();
        assertThat(returnedReferences).hasSize(1);

        assertThat(accountBalanceRepository.findById(aliceAcc.id()).orElseThrow().getAvailableBalance())
                .isEqualByComparingTo("400.00");
        assertThat(accountBalanceRepository.findById(bobAcc.id()).orElseThrow().getAvailableBalance())
                .isEqualByComparingTo("100.00");
        assertEntireLedgerBalanced();
    }

    @Test
    void concurrentMintsProduceConsistentBalanceEqualToLedgerEntriesSum() throws Exception {
        UnitMeshPrincipal alice = userPrincipal(UUID.randomUUID().toString());
        AccountDtos.AccountResponse aliceAcc = accountService.createAccount(alice, new AccountDtos.CreateAccountRequest("HTS", "Alice Mint"));

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    mintingService.mint(
                            alice,
                            new MintDtos.MintRequest(aliceAcc.id(), "100.00", "Concurrent mint " + idx),
                            "conc-mint-" + idx + "-" + UUID.randomUUID()
                    );
                } catch (Throwable t) {
                    errors.add(t);
                }
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(errors).isEmpty();
        BigDecimal expected = new BigDecimal("1000.00");
        BigDecimal projected = accountBalanceRepository.findById(aliceAcc.id()).orElseThrow().getAvailableBalance();
        BigDecimal fromLedger = entryRepository.computeUserAccountBalance(aliceAcc.id());

        assertThat(projected).isEqualByComparingTo(expected);
        assertThat(fromLedger).isEqualByComparingTo(expected);
        assertEntireLedgerBalanced();
    }

    @Test
    void forcedExceptionMidPostingRollsBackCompletelyWithZeroPartialWrites() {
        UnitMeshPrincipal alice = userPrincipal(UUID.randomUUID().toString());
        AccountDtos.AccountResponse aliceAcc = accountService.createAccount(alice, new AccountDtos.CreateAccountRequest("HTS", "Rollback Test"));

        long txCountBefore = transactionRepository.count();
        long entryCountBefore = entryRepository.count();

        doThrow(new RuntimeException("Simulated crash mid-posting"))
                .when(preCommitHook).beforeCommit(any());

        assertThatThrownBy(() -> mintingService.mint(
                alice,
                new MintDtos.MintRequest(aliceAcc.id(), "250.00", "Should roll back"),
                "rollback-key-" + UUID.randomUUID()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated crash mid-posting");

        assertThat(transactionRepository.count()).isEqualTo(txCountBefore);
        assertThat(entryRepository.count()).isEqualTo(entryCountBefore);
        assertThat(accountBalanceRepository.findById(aliceAcc.id()).orElseThrow().getAvailableBalance())
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(entryRepository.computeUserAccountBalance(aliceAcc.id()))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertEntireLedgerBalanced();
    }
}

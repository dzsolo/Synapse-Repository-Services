package org.sagebionetworks.repo.manager.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sagebionetworks.StackConfiguration;
import org.sagebionetworks.repo.manager.UserManager;
import org.sagebionetworks.repo.manager.message.PrincipalNameProvider;
import org.sagebionetworks.repo.manager.stack.ProdDetector;
import org.sagebionetworks.repo.manager.stack.StackStatusManager;
import org.sagebionetworks.repo.model.AuthorizationConstants;
import org.sagebionetworks.repo.model.AuthorizationConstants.BOOTSTRAP_PRINCIPAL;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.dao.NotificationEmailDAO;
import org.sagebionetworks.repo.model.dbo.ses.EmailQuarantineDao;
import org.sagebionetworks.repo.model.status.StackStatus;
import org.sagebionetworks.repo.model.status.StatusEnum;
import org.sagebionetworks.repo.web.NotFoundException;
import org.sagebionetworks.util.Clock;

@ExtendWith(MockitoExtension.class)
public class PasswordExpirationNotificationManagerTest {

	@Mock
	private AuthenticationDAO mockAuthDao;
	@Mock
	private NotificationEmailDAO mockNotificationEmailDao;
	@Mock
	private EmailQuarantineDao mockEmailQuarantineDao;
	@Mock
	private UserManager mockUserManager;
	@Mock
	private PasswordExpirationWarningSender mockWarningSender;
	@Mock
	private PrincipalNameProvider mockPrincipalNameProvider;
	@Mock
	private StackConfiguration mockStackConfiguration;
	@Mock
	private ProdDetector mockProdDetector;
	@Mock
	private StackStatusManager mockStackStatusManager;
	@Mock
	private Clock mockClock;

	@InjectMocks
	private PasswordExpirationNotificationManager manager;

	private static final int BATCH_SIZE = 500;

	private static final long ALICE = 111L;
	private static final long BOB = 222L;
	private static final long CAROL = 333L;

	private static final Date ALICE_EXPIRES_ON = Date.from(Instant.parse("2026-12-10T12:00:00Z"));
	private static final Date BOB_EXPIRES_ON = Date.from(Instant.parse("2026-12-15T12:00:00Z"));
	private static final Date CAROL_EXPIRES_ON = Date.from(Instant.parse("2026-12-17T12:00:00Z"));

	private Date now;
	private Date warningThreshold;
	private UserInfo sender;

	@BeforeEach
	public void before() {
		Instant nowInstant = Instant.parse("2026-12-03T12:00:00Z");
		now = Date.from(nowInstant);
		warningThreshold = Date.from(nowInstant.plus(PasswordExpirationNotificationManager.PASSWORD_EXPIRATION_WARNING_DAYS, ChronoUnit.DAYS));
		sender = new UserInfo(false, BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId(), AuthorizationConstants.DEFAULT_REALM_ID);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithProductionStagingStack() {
		when(mockStackConfiguration.isProductionStack()).thenReturn(true);
		when(mockProdDetector.isProductionStack()).thenReturn(Optional.of(false));

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(0, result);
		verifyNoInteractions(mockAuthDao, mockWarningSender, mockClock);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithUndetectedStack() {
		when(mockStackConfiguration.isProductionStack()).thenReturn(true);
		when(mockProdDetector.isProductionStack()).thenReturn(Optional.empty());

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(0, result);
		verifyNoInteractions(mockAuthDao, mockWarningSender, mockClock);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithDevStack() {
		when(mockStackConfiguration.isProductionStack()).thenReturn(false);
		stubBatches(BATCH_SIZE, List.of(ALICE));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(1, result);
		// A dev stack never asks the live stack whether it is live
		verifyNoInteractions(mockProdDetector);
		verify(mockWarningSender).sendWarning(sender, ALICE, "Alice", ALICE_EXPIRES_ON);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithNoUsers() {
		stubLiveStack();
		stubBatches(BATCH_SIZE, Collections.emptyList());

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(0, result);
		verifyNoInteractions(mockUserManager, mockWarningSender);
		verify(mockAuthDao, never()).setPasswordExpirationWarningSentOn(any());
	}

	@Test
	public void testWarnUsersOfPasswordExpiration() {
		stubLiveStack();
		stubBatches(BATCH_SIZE, List.of(ALICE, BOB));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);
		stubEligibleUser(BOB, "Bob", BOB_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(2, result);
		verify(mockWarningSender).sendWarning(sender, ALICE, "Alice", ALICE_EXPIRES_ON);
		verify(mockWarningSender).sendWarning(sender, BOB, "Bob", BOB_EXPIRES_ON);
		// Users that are emailed are marked by the sender, in the same transaction as the message
		verify(mockAuthDao, never()).setPasswordExpirationWarningSentOn(any());
		// The short batch ends the run without another query
		verify(mockAuthDao).getUsersToWarnOfPasswordExpiration(any(Date.class), any(Date.class), anyLong(), anyInt());
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithMultipleBatches() {
		int batchSize = 2;
		stubLiveStack();
		stubBatches(batchSize, List.of(ALICE, BOB), List.of(CAROL));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);
		stubEligibleUser(BOB, "Bob", BOB_EXPIRES_ON);
		stubEligibleUser(CAROL, "Carol", CAROL_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(batchSize);

		assertEquals(3, result);
		// The second batch starts after the last user of the first
		verify(mockAuthDao).getUsersToWarnOfPasswordExpiration(now, warningThreshold, Long.MIN_VALUE, batchSize);
		verify(mockAuthDao).getUsersToWarnOfPasswordExpiration(now, warningThreshold, BOB, batchSize);
		verify(mockWarningSender).sendWarning(sender, ALICE, "Alice", ALICE_EXPIRES_ON);
		verify(mockWarningSender).sendWarning(sender, BOB, "Bob", BOB_EXPIRES_ON);
		verify(mockWarningSender).sendWarning(sender, CAROL, "Carol", CAROL_EXPIRES_ON);
		// The sender is only looked up once per run
		verify(mockUserManager).getUserInfo(BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId());
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithLastBatchExactlyFull() {
		int batchSize = 2;
		stubLiveStack();
		stubBatches(batchSize, List.of(ALICE, BOB), Collections.emptyList());
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);
		stubEligibleUser(BOB, "Bob", BOB_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(batchSize);

		assertEquals(2, result);
		verify(mockAuthDao).getUsersToWarnOfPasswordExpiration(now, warningThreshold, BOB, batchSize);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithQuarantinedEmailAndBootstrapPrincipal() {
		long bootstrap = BOOTSTRAP_PRINCIPAL.THE_ADMIN_USER.getPrincipalId();
		stubLiveStack();
		stubBatches(BATCH_SIZE, List.of(bootstrap, ALICE, BOB));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);
		when(mockNotificationEmailDao.getNotificationEmailForPrincipal(BOB)).thenReturn("bounced@example.com");
		when(mockEmailQuarantineDao.isQuarantined("bounced@example.com")).thenReturn(true);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(3, result);
		verify(mockWarningSender).sendWarning(sender, ALICE, "Alice", ALICE_EXPIRES_ON);
		verify(mockWarningSender, never()).sendWarning(any(), eq(bootstrap), any(), any());
		verify(mockWarningSender, never()).sendWarning(any(), eq(BOB), any(), any());
		// Users that can never receive the email are marked without one, so they are not retried on every run
		verify(mockAuthDao).setPasswordExpirationWarningSentOn(List.of(bootstrap));
		verify(mockAuthDao).setPasswordExpirationWarningSentOn(List.of(BOB));
		verify(mockNotificationEmailDao, never()).getNotificationEmailForPrincipal(bootstrap);
		verify(mockAuthDao, never()).getPasswordExpiresOn(BOB);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithSendFailure() {
		int batchSize = 2;
		stubLiveStack();
		stubBatches(batchSize, List.of(ALICE, BOB), Collections.emptyList());
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);
		stubEligibleUser(BOB, "Bob", BOB_EXPIRES_ON);
		doThrow(new RuntimeException("email service unavailable")).when(mockWarningSender).sendWarning(sender, ALICE, "Alice", ALICE_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(batchSize);

		assertEquals(2, result);
		verify(mockWarningSender).sendWarning(sender, BOB, "Bob", BOB_EXPIRES_ON);
		// The failed user is left unmarked so the next run retries them
		verify(mockAuthDao, never()).setPasswordExpirationWarningSentOn(any());
		// Paging past the failed user keeps them out of the rest of this run
		verify(mockAuthDao).getUsersToWarnOfPasswordExpiration(now, warningThreshold, BOB, batchSize);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithLookupFailure() {
		stubLiveStack();
		stubBatches(BATCH_SIZE, List.of(ALICE, BOB));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		when(mockNotificationEmailDao.getNotificationEmailForPrincipal(ALICE)).thenThrow(new NotFoundException("no notification email"));
		stubEligibleUser(BOB, "Bob", BOB_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(2, result);
		verify(mockWarningSender, never()).sendWarning(any(), eq(ALICE), any(), any());
		verify(mockWarningSender).sendWarning(sender, BOB, "Bob", BOB_EXPIRES_ON);
		// The user whose lookup failed is left unmarked so the next run retries them
		verify(mockAuthDao, never()).setPasswordExpirationWarningSentOn(any());
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithMarkFailureForQuarantinedUser() {
		stubLiveStack();
		stubBatches(BATCH_SIZE, List.of(ALICE, BOB));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE);
		when(mockNotificationEmailDao.getNotificationEmailForPrincipal(ALICE)).thenReturn("bounced@example.com");
		when(mockEmailQuarantineDao.isQuarantined("bounced@example.com")).thenReturn(true);
		doThrow(new RuntimeException("database unavailable")).when(mockAuthDao).setPasswordExpirationWarningSentOn(List.of(ALICE));
		stubEligibleUser(BOB, "Bob", BOB_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(2, result);
		// One user's failure does not stop the rest of the run
		verify(mockWarningSender).sendWarning(sender, BOB, "Bob", BOB_EXPIRES_ON);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithStackLeavingReadWrite() {
		int batchSize = 2;
		stubLiveStack();
		stubBatches(batchSize, List.of(ALICE, BOB));
		stubSender();
		stubStackStatus(StatusEnum.READ_WRITE, StatusEnum.READ_ONLY);
		stubEligibleUser(ALICE, "Alice", ALICE_EXPIRES_ON);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(batchSize);

		assertEquals(1, result);
		verify(mockWarningSender).sendWarning(sender, ALICE, "Alice", ALICE_EXPIRES_ON);
		// The remaining users are left for the next run, and no further batch is fetched
		verify(mockWarningSender, never()).sendWarning(any(), eq(BOB), any(), any());
		verify(mockNotificationEmailDao, never()).getNotificationEmailForPrincipal(BOB);
		verify(mockAuthDao, never()).getUsersToWarnOfPasswordExpiration(now, warningThreshold, BOB, batchSize);
	}

	@Test
	public void testWarnUsersOfPasswordExpirationWithReadOnlyStack() {
		stubLiveStack();
		stubBatches(BATCH_SIZE, List.of(ALICE, BOB));
		stubSender();
		stubStackStatus(StatusEnum.READ_ONLY);

		// call under test
		int result = manager.warnUsersOfPasswordExpiration(BATCH_SIZE);

		assertEquals(0, result);
		verifyNoInteractions(mockWarningSender, mockNotificationEmailDao);
		verify(mockAuthDao, never()).setPasswordExpirationWarningSentOn(any());
	}

	private void stubLiveStack() {
		when(mockStackConfiguration.isProductionStack()).thenReturn(true);
		when(mockProdDetector.isProductionStack()).thenReturn(Optional.of(true));
	}

	@SafeVarargs
	private void stubBatches(int batchSize, List<Long>... batches) {
		when(mockClock.now()).thenReturn(now);
		long afterPrincipalId = Long.MIN_VALUE;
		for (List<Long> batch : batches) {
			when(mockAuthDao.getUsersToWarnOfPasswordExpiration(now, warningThreshold, afterPrincipalId, batchSize)).thenReturn(batch);
			if (!batch.isEmpty()) {
				afterPrincipalId = batch.get(batch.size() - 1);
			}
		}
	}

	private void stubStackStatus(StatusEnum... statuses) {
		StackStatus first = new StackStatus();
		first.setStatus(statuses[0]);
		StackStatus[] rest = new StackStatus[statuses.length - 1];
		for (int i = 1; i < statuses.length; i++) {
			rest[i - 1] = new StackStatus();
			rest[i - 1].setStatus(statuses[i]);
		}
		when(mockStackStatusManager.getCurrentStatus()).thenReturn(first, rest);
	}

	private void stubSender() {
		when(mockUserManager.getUserInfo(BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId())).thenReturn(sender);
	}

	private void stubEligibleUser(long userId, String displayName, Date expiresOn) {
		String email = displayName.toLowerCase() + "@example.com";
		when(mockNotificationEmailDao.getNotificationEmailForPrincipal(userId)).thenReturn(email);
		when(mockEmailQuarantineDao.isQuarantined(email)).thenReturn(false);
		when(mockAuthDao.getPasswordExpiresOn(userId)).thenReturn(Optional.of(expiresOn));
		when(mockPrincipalNameProvider.getPrincipalName(userId)).thenReturn(displayName);
	}
}

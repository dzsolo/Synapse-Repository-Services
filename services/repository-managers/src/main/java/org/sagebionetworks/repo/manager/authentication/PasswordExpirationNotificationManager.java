package org.sagebionetworks.repo.manager.authentication;

import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.sagebionetworks.StackConfiguration;
import org.sagebionetworks.repo.manager.UserManager;
import org.sagebionetworks.repo.manager.message.PrincipalNameProvider;
import org.sagebionetworks.repo.manager.stack.ProdDetector;
import org.sagebionetworks.repo.manager.stack.StackStatusManager;
import org.sagebionetworks.repo.model.AuthorizationConstants.BOOTSTRAP_PRINCIPAL;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.dao.NotificationEmailDAO;
import org.sagebionetworks.repo.model.dbo.ses.EmailQuarantineDao;
import org.sagebionetworks.repo.model.status.StatusEnum;
import org.sagebionetworks.util.Clock;
import org.springframework.stereotype.Service;

/**
 * Notifies users in advance that their password is about to expire.
 */
@Service
public class PasswordExpirationNotificationManager {

	private static final Logger LOG = LogManager.getLogger(PasswordExpirationNotificationManager.class);

	/**
	 * Number of days before a password expires that the user is warned
	 */
	public static final int PASSWORD_EXPIRATION_WARNING_DAYS = 15;

	private final AuthenticationDAO authDao;
	private final NotificationEmailDAO notificationEmailDao;
	private final EmailQuarantineDao emailQuarantineDao;
	private final UserManager userManager;
	private final PasswordExpirationWarningSender warningSender;
	private final PrincipalNameProvider principalNameProvider;
	private final StackConfiguration stackConfiguration;
	private final ProdDetector prodDetector;
	private final StackStatusManager stackStatusManager;
	private final Clock clock;

	public PasswordExpirationNotificationManager(AuthenticationDAO authDao, NotificationEmailDAO notificationEmailDao,
			EmailQuarantineDao emailQuarantineDao, UserManager userManager, PasswordExpirationWarningSender warningSender,
			PrincipalNameProvider principalNameProvider, StackConfiguration stackConfiguration, ProdDetector prodDetector,
			StackStatusManager stackStatusManager, Clock clock) {
		this.authDao = authDao;
		this.notificationEmailDao = notificationEmailDao;
		this.emailQuarantineDao = emailQuarantineDao;
		this.userManager = userManager;
		this.warningSender = warningSender;
		this.principalNameProvider = principalNameProvider;
		this.stackConfiguration = stackConfiguration;
		this.prodDetector = prodDetector;
		this.stackStatusManager = stackStatusManager;
		this.clock = clock;
	}

	/**
	 * Warns every user whose password expires within {@link #PASSWORD_EXPIRATION_WARNING_DAYS} days and who has not
	 * yet been warned for their current password, in batches of the given size. Each user is emailed once at their
	 * notification address; users whose address is quarantined are recorded as warned without an email. A user whose
	 * warning fails is left unwarned and is retried by the next call. Stops early if the stack leaves read-write
	 * mode. Does nothing on a production staging stack, or on a production stack that cannot determine whether it is
	 * the live stack.
	 *
	 * @param batchSize The maximum number of users to fetch per batch
	 * @return The number of users processed, including those that were skipped or failed
	 */
	public int warnUsersOfPasswordExpiration(int batchSize) {
		if (isProductionStaging()) {
			return 0;
		}

		Date now = clock.now();
		Date warningThreshold = Date.from(now.toInstant().plus(PASSWORD_EXPIRATION_WARNING_DAYS, ChronoUnit.DAYS));

		UserInfo sender = null;
		// Users that fail stay unwarned, so batches are paged by id rather than re-queried from the start, which would
		// return the failed users again in every batch of this run
		long afterPrincipalId = Long.MIN_VALUE;
		int processedCount = 0;
		List<Long> batch;

		do {
			batch = authDao.getUsersToWarnOfPasswordExpiration(now, warningThreshold, afterPrincipalId, batchSize);
			if (batch.isEmpty()) {
				break;
			}
			if (sender == null) {
				sender = userManager.getUserInfo(BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId());
			}
			for (Long userId : batch) {
				// Every write fails once the stack is read-only (e.g. during migration), so the remaining users are left
				// for the next run instead of each failing in turn
				if (!isStackReadWrite()) {
					LOG.warn("Stopping password expiration warnings: the stack is no longer in read-write mode.");
					return processedCount;
				}
				warnUser(sender, userId);
				processedCount++;
			}
			afterPrincipalId = batch.get(batch.size() - 1);
			// A short batch means there are no more users to process
		} while (batch.size() == batchSize);

		return processedCount;
	}

	/*
	 * Staging sees the same migrated credentials as the live stack, so warning from there would send users a
	 * duplicate email. A stack that cannot tell whether it is live is treated as staging, and the next run tries
	 * again. Dev stacks are never staging, so they do not depend on reaching the live stack to find out.
	 */
	boolean isProductionStaging() {
		if (!stackConfiguration.isProductionStack()) {
			return false;
		}
		Optional<Boolean> isLive = prodDetector.isProductionStack();
		if (isLive.isEmpty()) {
			// Logged here as well as by the detector so that a run skipped on the live stack is attributable to
			// this feature
			LOG.warn("Skipping password expiration warnings: could not determine whether this is the live stack.");
			return true;
		}
		return !isLive.get();
	}

	private boolean isStackReadWrite() {
		return StatusEnum.READ_WRITE.equals(stackStatusManager.getCurrentStatus().getStatus());
	}

	void warnUser(UserInfo sender, Long userId) {
		try {
			// Bootstrap principals and quarantined addresses will never receive the email, so they are recorded as
			// warned to stop them from being retried on every run
			if (BOOTSTRAP_PRINCIPAL.isBootstrapPrincipalId(userId)) {
				authDao.setPasswordExpirationWarningSentOn(List.of(userId));
				return;
			}

			String email = notificationEmailDao.getNotificationEmailForPrincipal(userId);

			if (emailQuarantineDao.isQuarantined(email)) {
				LOG.info("Skipping password expiration warning for user {}: the notification email is quarantined", userId);
				authDao.setPasswordExpirationWarningSentOn(List.of(userId));
				return;
			}

			Date expiresOn = authDao.getPasswordExpiresOn(userId)
					.orElseThrow(() -> new IllegalStateException("The password of user " + userId + " has no expiration date"));

			warningSender.sendWarning(sender, userId, principalNameProvider.getPrincipalName(userId), expiresOn);
		} catch (Exception e) {
			// Retries are bounded: once the password expires the user is no longer within the warning window
			LOG.error("Failed to warn user {} of password expiration, will retry on the next run", userId, e);
		}
	}

}

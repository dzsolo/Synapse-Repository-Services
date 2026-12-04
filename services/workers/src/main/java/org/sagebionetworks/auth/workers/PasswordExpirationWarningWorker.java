package org.sagebionetworks.auth.workers;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.sagebionetworks.repo.manager.authentication.PasswordExpirationNotificationManager;
import org.sagebionetworks.repo.manager.feature.FeatureManager;
import org.sagebionetworks.repo.model.feature.Feature;
import org.sagebionetworks.util.progress.ProgressCallback;
import org.sagebionetworks.util.progress.ProgressingRunner;
import org.springframework.stereotype.Service;

/**
 * Emails users whose password is about to expire, see {@link PasswordExpirationNotificationManager}.
 */
@Service
public class PasswordExpirationWarningWorker implements ProgressingRunner {

	static final int BATCH_SIZE = 500;
	private static final Logger LOG = LogManager.getLogger(PasswordExpirationWarningWorker.class);

	private final PasswordExpirationNotificationManager notificationManager;
	private final FeatureManager featureManager;

	public PasswordExpirationWarningWorker(PasswordExpirationNotificationManager notificationManager, FeatureManager featureManager) {
		this.notificationManager = notificationManager;
		this.featureManager = featureManager;
	}

	@Override
	public void run(ProgressCallback progressCallback) throws Exception {
		try {
			if (!featureManager.isFeatureEnabled(Feature.PASSWORD_EXPIRATION_WARNING)) {
				LOG.warn("Password expiration warning feature disabled, will not run.");
				return;
			}

			LOG.info("Warning users of password expiration...");
			int processedCount = notificationManager.warnUsersOfPasswordExpiration(BATCH_SIZE);
			LOG.info("Warning users of password expiration...DONE (Processed Count: {})", processedCount);
		} catch (Throwable e) {
			LOG.error(e.getMessage(), e);
		}
	}

}

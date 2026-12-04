package org.sagebionetworks.repo.manager.authentication;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.sagebionetworks.repo.manager.message.MessageTemplate;
import org.sagebionetworks.repo.manager.message.TemplatedMessageSender;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.transactions.WriteTransaction;
import org.springframework.stereotype.Service;

/**
 * Sends a single password expiration warning and records that it was sent, as one unit: either both happen or
 * neither does.
 */
@Service
public class PasswordExpirationWarningSender {

	static final String TEMPLATE_FILE = "message/PasswordExpirationWarningNotification.html.vtl";

	static final String SUBJECT = "Action Required: Your Synapse Password Is About to Expire";

	// Users are spread across time zones, so the exact expiration time is given in UTC rather than as a bare date in
	// the server's zone, which can be a day later than the user's local date
	private static final DateTimeFormatter EXPIRATION_FORMAT = DateTimeFormatter
			.ofPattern("MMMM d, yyyy 'at' HH:mm 'UTC'", Locale.US)
			.withZone(ZoneOffset.UTC);

	private final AuthenticationDAO authDao;
	private final TemplatedMessageSender templatedMessageSender;

	public PasswordExpirationWarningSender(AuthenticationDAO authDao, TemplatedMessageSender templatedMessageSender) {
		this.authDao = authDao;
		this.templatedMessageSender = templatedMessageSender;
	}

	/**
	 * Records that the user was warned and creates the warning message to them. If either fails nothing is kept, so
	 * the user remains eligible for a warning.
	 *
	 * @param sender      The principal the message is sent from
	 * @param userId      The user to warn
	 * @param displayName The user's display name used in the message
	 * @param expiresOn   The expiration date of the user's password
	 */
	@WriteTransaction
	public void sendWarning(UserInfo sender, Long userId, String displayName, Date expiresOn) {
		// The email is delivered by the message worker only after this transaction commits, so recording the warning
		// in the same transaction means a user can neither be marked without being emailed nor emailed without being
		// marked. This bean is separate from its caller because the transaction proxy does not apply to self calls.
		authDao.setPasswordExpirationWarningSentOn(List.of(userId));

		String expirationDate = EXPIRATION_FORMAT.format(expiresOn.toInstant());

		templatedMessageSender.sendMessage(MessageTemplate.builder()
				.withSender(sender)
				.withRecipients(Collections.singleton(userId.toString()))
				.withTemplateFile(TEMPLATE_FILE)
				.withSubject(SUBJECT)
				.withIgnoreNotificationSettings(true)
				.withContext(Map.of(
						"displayName", displayName,
						"expirationDate", expirationDate))
				.build());
	}

}

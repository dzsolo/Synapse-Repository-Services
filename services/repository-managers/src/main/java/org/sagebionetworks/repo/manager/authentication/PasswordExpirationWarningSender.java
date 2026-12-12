package org.sagebionetworks.repo.manager.authentication;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.sagebionetworks.repo.manager.EmailUtils;
import org.sagebionetworks.repo.manager.MessageManager;
import org.sagebionetworks.repo.manager.file.FileHandleManager;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.message.MessageToUser;
import org.sagebionetworks.repo.transactions.WriteTransaction;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;

import com.google.common.html.HtmlEscapers;

/**
 * Sends a single password expiration warning and records that it was sent, as one unit: either both happen or
 * neither does.
 */
@Service
public class PasswordExpirationWarningSender {

	static final String TEMPLATE_FILE = "message/PasswordExpirationWarningTemplate.html";

	static final String TEMPLATE_KEY_EXPIRATION_DATE = "#expirationDate#";

	static final String SUBJECT = "Action Required: Your Synapse Password Is About to Expire";

	// Users are spread across time zones, so the exact expiration time is given in UTC rather than as a bare date in
	// the server's zone, which can be a day later than the user's local date
	private static final DateTimeFormatter EXPIRATION_FORMAT = DateTimeFormatter
			.ofPattern("MMMM d, yyyy 'at' HH:mm 'UTC'", Locale.US)
			.withZone(ZoneOffset.UTC);

	private final AuthenticationDAO authDao;
	private final FileHandleManager fileHandleManager;
	private final MessageManager messageManager;

	public PasswordExpirationWarningSender(AuthenticationDAO authDao, FileHandleManager fileHandleManager, MessageManager messageManager) {
		this.authDao = authDao;
		this.fileHandleManager = fileHandleManager;
		this.messageManager = messageManager;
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

		String messageBody = buildMessageBody(displayName, expiresOn);

		MessageToUser message = new MessageToUser()
				.setSubject(SUBJECT)
				.setRecipients(Collections.singleton(userId.toString()))
				.setFileHandleId(storeMessageBody(sender, messageBody))
				.setIsNotificationMessage(true)
				// The message worker appends these links after the body, which would fall outside the wrapper's
				// closing </html>. A security notice should not be unsubscribable anyway.
				.setWithUnsubscribeLink(false)
				.setWithProfileSettingLink(false);

		messageManager.createMessage(sender, message, true);
	}

	static String buildMessageBody(String displayName, Date expiresOn) {
		// Display names are user-entered, and template substitution does not escape values
		String content = EmailUtils.readMailTemplate(TEMPLATE_FILE, Map.of(
				EmailUtils.TEMPLATE_KEY_DISPLAY_NAME, HtmlEscapers.htmlEscaper().escape(displayName),
				TEMPLATE_KEY_EXPIRATION_DATE, EXPIRATION_FORMAT.format(expiresOn.toInstant())));
		return EmailUtils.wrapEmailContent(content, SUBJECT);
	}

	private String storeMessageBody(UserInfo sender, String messageBody) {
		try {
			return fileHandleManager.createCompressedFileFromString(sender.getId().toString(), Date.from(Instant.now()),
					messageBody, MimeTypeUtils.TEXT_HTML_VALUE).getId();
		} catch (IOException e) {
			throw new IllegalStateException(e.getMessage(), e);
		}
	}

}

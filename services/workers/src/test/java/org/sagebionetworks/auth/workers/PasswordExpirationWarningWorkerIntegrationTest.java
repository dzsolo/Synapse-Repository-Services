package org.sagebionetworks.auth.workers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.sagebionetworks.StackConfigurationSingleton;
import org.sagebionetworks.aws.SynapseS3Client;
import org.sagebionetworks.repo.manager.AuthenticationManager;
import org.sagebionetworks.repo.manager.S3TestUtils;
import org.sagebionetworks.repo.manager.UserManager;
import org.sagebionetworks.repo.model.AuthorizationConstants;
import org.sagebionetworks.repo.model.AuthorizationConstants.BOOTSTRAP_PRINCIPAL;
import org.sagebionetworks.repo.model.MessageDAO;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.auth.NewUser;
import org.sagebionetworks.repo.model.dbo.DBOBasicDao;
import org.sagebionetworks.repo.model.dbo.persistence.DBOCredential;
import org.sagebionetworks.repo.model.message.MessageSortBy;
import org.sagebionetworks.util.Pair;
import org.sagebionetworks.util.TimeUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(locations = { "classpath:test-context.xml" })
public class PasswordExpirationWarningWorkerIntegrationTest {

	private static final long MAX_WAIT_MS = 2 * 60 * 1000;

	@Autowired
	private Scheduler scheduler;
	@Autowired
	private UserManager userManager;
	@Autowired
	private AuthenticationManager authenticationManager;
	@Autowired
	private AuthenticationDAO authDao;
	@Autowired
	private DBOBasicDao basicDao;
	@Autowired
	private SynapseS3Client s3Client;
	@Autowired
	private MessageDAO messageDao;

	private String bucket;
	private String userName;
	private String emailKey;
	private Long userId;
	private Instant expiresOn;

	@BeforeEach
	public void before() {
		bucket = StackConfigurationSingleton.singleton().getS3Bucket();
		userName = "passwordexpiration" + UUID.randomUUID().toString().replace("-", "");
		String email = userName + "@test.sagebase.org";
		// On dev stacks emails are not delivered; each one is written to the stack bucket under the recipient address
		emailKey = email + ".json";
		S3TestUtils.deleteFile(bucket, emailKey, s3Client);

		NewUser newUser = new NewUser();
		newUser.setUserName(userName);
		newUser.setEmail(email);
		userId = userManager.createUser(newUser);
		authenticationManager.setPassword(userId, UUID.randomUUID().toString());

		// A new password expires far in the future, so it is moved into the warning window
		expiresOn = Instant.now().plus(10, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		DBOCredential credential = basicDao.getObjectByPrimaryKey(DBOCredential.class,
				new MapSqlParameterSource("principalId", userId)).get();
		credential.setExpiresOn(Date.from(expiresOn));
		basicDao.update(credential);
	}

	@AfterEach
	public void after() {
		S3TestUtils.deleteFile(bucket, emailKey, s3Client);
		if (userId != null) {
			deleteWarningMessages();
			userManager.deletePrincipal(new UserInfo(true, BOOTSTRAP_PRINCIPAL.THE_ADMIN_USER.getPrincipalId(),
					AuthorizationConstants.DEFAULT_REALM_ID), userId);
		}
	}

	@Test
	public void testRun() throws Exception {
		assertEquals(List.of(userId), getUserIfEligible());

		Trigger trigger = scheduler.getTrigger(new TriggerKey("passwordExpirationWarningWorkerTrigger"));

		// call under test
		scheduler.triggerJob(trigger.getJobKey(), trigger.getJobDataMap());

		TimeUtils.waitFor(MAX_WAIT_MS, 1000L, () -> new Pair<Boolean, Void>(getUserIfEligible().isEmpty(), null));

		assertTrue(S3TestUtils.doesFileExist(bucket, emailKey, s3Client, MAX_WAIT_MS),
				"The warning email was not delivered to " + emailKey);

		MimeMessage email = readEmail();
		assertEquals("Action Required: Your Synapse Password Is About to Expire", email.getSubject());

		String body = (String) ((MimeMultipart) email.getContent()).getBodyPart(0).getContent();
		String expirationDate = DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' HH:mm 'UTC'", Locale.US)
				.withZone(ZoneOffset.UTC).format(expiresOn);
		assertTrue(body.contains("Hi " + userName + ","));
		assertTrue(body.contains("<b>" + expirationDate + "</b>"));
		assertTrue(body.contains("/password-reset/password-reset-image.png"));
		assertTrue(body.contains("/shared/logo-mark.png"));
		// The message worker appends unsubscribe and profile setting links after the body unless they are turned off,
		// which would place them outside the shared layout
		assertTrue(body.strip().endsWith("</html>"));
		assertFalse(body.contains("unsubscribe"));
	}

	// A message recipient cannot be deleted while the message exists. Looking the message up through the sender also
	// finds it if the test failed before the message worker delivered it.
	private void deleteWarningMessages() {
		String senderId = BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId().toString();
		messageDao.getSentMessages(senderId, MessageSortBy.SEND_DATE, true, 100, 0).stream()
				.filter(message -> message.getRecipients().contains(userId.toString()))
				.forEach(message -> messageDao.deleteMessage(message.getId()));
	}

	private List<Long> getUserIfEligible() {
		Date windowStart = Date.from(expiresOn.minus(1, ChronoUnit.MINUTES));
		Date windowEnd = Date.from(expiresOn.plus(1, ChronoUnit.MINUTES));
		return authDao.getUsersToWarnOfPasswordExpiration(windowStart, windowEnd, userId - 1, 1);
	}

	private MimeMessage readEmail() throws Exception {
		String rawEmail = S3TestUtils.getObjectAsString(bucket, emailKey, s3Client);
		return new MimeMessage(Session.getDefaultInstance(new Properties()),
				new ByteArrayInputStream(rawEmail.getBytes(StandardCharsets.UTF_8)));
	}

}

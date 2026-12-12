package org.sagebionetworks.repo.manager.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sagebionetworks.StackConfigurationSingleton;
import org.sagebionetworks.repo.manager.EmailUtils;
import org.sagebionetworks.repo.manager.MessageManager;
import org.sagebionetworks.repo.manager.file.FileHandleManager;
import org.sagebionetworks.repo.model.AuthorizationConstants;
import org.sagebionetworks.repo.model.AuthorizationConstants.BOOTSTRAP_PRINCIPAL;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.file.S3FileHandle;
import org.sagebionetworks.repo.model.message.MessageToUser;

@ExtendWith(MockitoExtension.class)
public class PasswordExpirationWarningSenderTest {

	@Mock
	private AuthenticationDAO mockAuthDao;
	@Mock
	private FileHandleManager mockFileHandleManager;
	@Mock
	private MessageManager mockMessageManager;

	@InjectMocks
	private PasswordExpirationWarningSender warningSender;

	@Captor
	private ArgumentCaptor<MessageToUser> messageCaptor;

	private static final long USER_ID = 111L;
	private static final String FILE_HANDLE_ID = "222";
	// Early in the UTC day, which is still the previous day in the Americas
	private static final Date EXPIRES_ON = Date.from(Instant.parse("2026-12-10T02:05:00Z"));

	private UserInfo sender;
	private String expectedBody;
	private MessageToUser expectedMessage;

	@BeforeEach
	public void before() {
		sender = new UserInfo(false, BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId(), AuthorizationConstants.DEFAULT_REALM_ID);
		expectedBody = PasswordExpirationWarningSender.buildMessageBody("Alice", EXPIRES_ON);
		expectedMessage = new MessageToUser()
				.setSubject("Action Required: Your Synapse Password Is About to Expire")
				.setRecipients(Collections.singleton(String.valueOf(USER_ID)))
				.setFileHandleId(FILE_HANDLE_ID)
				.setIsNotificationMessage(true)
				.setWithUnsubscribeLink(false)
				.setWithProfileSettingLink(false);
	}

	private void stubStoreBody() throws Exception {
		when(mockFileHandleManager.createCompressedFileFromString(eq(sender.getId().toString()), any(Date.class), eq(expectedBody),
				eq("text/html"))).thenReturn(new S3FileHandle().setId(FILE_HANDLE_ID));
	}

	@Test
	public void testSendWarning() throws Exception {
		stubStoreBody();

		// call under test
		warningSender.sendWarning(sender, USER_ID, "Alice", EXPIRES_ON);

		InOrder inOrder = inOrder(mockAuthDao, mockFileHandleManager, mockMessageManager);
		inOrder.verify(mockAuthDao).setPasswordExpirationWarningSentOn(List.of(USER_ID));
		inOrder.verify(mockFileHandleManager).createCompressedFileFromString(eq(sender.getId().toString()), any(Date.class),
				eq(expectedBody), eq("text/html"));
		inOrder.verify(mockMessageManager).createMessage(sender, expectedMessage, true);
	}

	@Test
	public void testSendWarningWithFooterLinksDisabled() throws Exception {
		stubStoreBody();

		// call under test
		warningSender.sendWarning(sender, USER_ID, "Alice", EXPIRES_ON);

		verify(mockMessageManager).createMessage(eq(sender), messageCaptor.capture(), eq(true));
		MessageToUser message = messageCaptor.getValue();
		// The message worker appends these links after the body, which would place them outside the wrapper's </html>
		assertFalse(message.getWithUnsubscribeLink());
		assertFalse(message.getWithProfileSettingLink());
		// With both links off, the worker sends the stored body unchanged
		assertEquals(expectedBody, EmailUtils.createEmailBodyFromHtml(expectedBody, null, null));
	}

	@Test
	public void testSendWarningWithSendFailure() throws Exception {
		stubStoreBody();
		RuntimeException failure = new RuntimeException("message service unavailable");
		when(mockMessageManager.createMessage(sender, expectedMessage, true)).thenThrow(failure);

		RuntimeException result = assertThrows(RuntimeException.class, () -> {
			// call under test
			warningSender.sendWarning(sender, USER_ID, "Alice", EXPIRES_ON);
		});

		// The failure propagates so the transaction, including the mark, is rolled back
		assertEquals(failure, result);
	}

	@Test
	public void testBuildMessageBody() {
		String imageBaseUrl = StackConfigurationSingleton.singleton().getEmailImagesBaseUrl();

		// call under test
		String body = PasswordExpirationWarningSender.buildMessageBody("Alice", EXPIRES_ON);

		// Wrapped in the shared layout, with the password reset image at the top
		assertTrue(body.contains("<title>Action Required: Your Synapse Password Is About to Expire</title>"));
		assertTrue(body.contains(imageBaseUrl + "/shared/logo-mark.png"));
		assertTrue(body.contains(imageBaseUrl + "/password-reset/password-reset-image.png"));
		assertTrue(body.contains("Hi Alice,"));
		assertTrue(body.contains("<b>December 10, 2026 at 02:05 UTC</b>"));
		assertTrue(body.strip().endsWith("</html>"));
		assertFalse(body.contains("#displayName#"));
		assertFalse(body.contains("#expirationDate#"));
		assertFalse(body.contains("#imageBaseUrl#"));
		assertFalse(body.contains("#content#"));
	}

	@Test
	public void testBuildMessageBodyWithHtmlInDisplayName() {
		// call under test
		String body = PasswordExpirationWarningSender.buildMessageBody("<a href=\"https://evil.example\">Alice</a>", EXPIRES_ON);

		assertTrue(body.contains("Hi &lt;a href=&quot;https://evil.example&quot;&gt;Alice&lt;/a&gt;,"));
		assertFalse(body.contains("evil.example\">"));
	}
}

package org.sagebionetworks.repo.manager.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sagebionetworks.repo.manager.message.MessageTemplate;
import org.sagebionetworks.repo.manager.message.TemplatedMessageSender;
import org.sagebionetworks.repo.model.AuthorizationConstants;
import org.sagebionetworks.repo.model.AuthorizationConstants.BOOTSTRAP_PRINCIPAL;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.message.MessageToUser;

@ExtendWith(MockitoExtension.class)
public class PasswordExpirationWarningSenderTest {

	@Mock
	private AuthenticationDAO mockAuthDao;
	@Mock
	private TemplatedMessageSender mockTemplatedMessageSender;

	@InjectMocks
	private PasswordExpirationWarningSender warningSender;

	private static final long USER_ID = 111L;
	// Early in the UTC day, which is still the previous day in the Americas
	private static final Date EXPIRES_ON = Date.from(Instant.parse("2026-12-10T02:05:00Z"));

	private UserInfo sender;
	private MessageTemplate expectedTemplate;

	@BeforeEach
	public void before() {
		sender = new UserInfo(false, BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId(), AuthorizationConstants.DEFAULT_REALM_ID);
		expectedTemplate = MessageTemplate.builder()
				.withSender(sender)
				.withRecipients(Collections.singleton(String.valueOf(USER_ID)))
				.withTemplateFile("message/PasswordExpirationWarningNotification.html.vtl")
				.withSubject("Action Required: Your Synapse Password Is About to Expire")
				.withIgnoreNotificationSettings(true)
				.withContext(Map.of("displayName", "Alice", "expirationDate", "December 10, 2026 at 02:05 UTC"))
				.build();
	}

	@Test
	public void testSendWarning() {
		when(mockTemplatedMessageSender.sendMessage(expectedTemplate)).thenReturn(new MessageToUser().setId("1"));

		// call under test
		warningSender.sendWarning(sender, USER_ID, "Alice", EXPIRES_ON);

		InOrder inOrder = inOrder(mockAuthDao, mockTemplatedMessageSender);
		inOrder.verify(mockAuthDao).setPasswordExpirationWarningSentOn(List.of(USER_ID));
		inOrder.verify(mockTemplatedMessageSender).sendMessage(expectedTemplate);
	}

	@Test
	public void testSendWarningWithSendFailure() {
		RuntimeException failure = new RuntimeException("email service unavailable");
		when(mockTemplatedMessageSender.sendMessage(expectedTemplate)).thenThrow(failure);

		RuntimeException result = assertThrows(RuntimeException.class, () -> {
			// call under test
			warningSender.sendWarning(sender, USER_ID, "Alice", EXPIRES_ON);
		});

		// The failure propagates so the transaction, including the mark, is rolled back
		assertEquals(failure, result);
	}
}

package org.sagebionetworks.repo.manager.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.sagebionetworks.repo.manager.AuthenticationManager;
import org.sagebionetworks.repo.manager.UserManager;
import org.sagebionetworks.repo.model.AuthorizationConstants;
import org.sagebionetworks.repo.model.AuthorizationConstants.BOOTSTRAP_PRINCIPAL;
import org.sagebionetworks.repo.model.UserInfo;
import org.sagebionetworks.repo.model.auth.AuthenticationDAO;
import org.sagebionetworks.repo.model.auth.NewUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(locations = { "classpath:test-context.xml" })
public class PasswordExpirationWarningSenderAutowiredTest {

	@Autowired
	private PasswordExpirationWarningSender warningSender;

	@Autowired
	private AuthenticationManager authenticationManager;

	@Autowired
	private AuthenticationDAO authDao;

	@Autowired
	private UserManager userManager;

	private Long userId;

	@BeforeEach
	public void before() {
		NewUser newUser = new NewUser();
		String name = "passwordExpiration" + UUID.randomUUID().toString().replace("-", "");
		newUser.setUserName(name);
		newUser.setEmail(name + "@test.sagebase.org");
		userId = userManager.createUser(newUser);
		authenticationManager.setPassword(userId, UUID.randomUUID().toString());
	}

	@AfterEach
	public void after() {
		if (userId != null) {
			userManager.deletePrincipal(new UserInfo(true, BOOTSTRAP_PRINCIPAL.THE_ADMIN_USER.getPrincipalId(), AuthorizationConstants.DEFAULT_REALM_ID), userId);
		}
	}

	@Test
	public void testSendWarningWithFailureAfterMark() {
		UserInfo sender = userManager.getUserInfo(BOOTSTRAP_PRINCIPAL.DATA_ACCESS_NOTFICATIONS_SENDER.getPrincipalId());
		Date expiresOn = authDao.getPasswordExpiresOn(userId).get();

		assertEquals(List.of(userId), getUserIfEligible(expiresOn));

		// A null display name fails while building the message, after the user was marked in the same transaction
		assertThrows(NullPointerException.class, () -> {
			// call under test
			warningSender.sendWarning(sender, userId, null, expiresOn);
		});

		// The mark was rolled back with the failed message, so the user is still eligible for a warning
		assertEquals(List.of(userId), getUserIfEligible(expiresOn));
	}

	private List<Long> getUserIfEligible(Date expiresOn) {
		Date windowStart = Date.from(expiresOn.toInstant().minus(1, ChronoUnit.MINUTES));
		Date windowEnd = Date.from(expiresOn.toInstant().plus(1, ChronoUnit.MINUTES));
		return authDao.getUsersToWarnOfPasswordExpiration(windowStart, windowEnd, userId - 1, 1);
	}
}

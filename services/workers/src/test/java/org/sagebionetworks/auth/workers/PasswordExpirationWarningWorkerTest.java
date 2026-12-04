package org.sagebionetworks.auth.workers;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sagebionetworks.repo.manager.authentication.PasswordExpirationNotificationManager;
import org.sagebionetworks.repo.manager.feature.FeatureManager;
import org.sagebionetworks.repo.model.feature.Feature;
import org.sagebionetworks.util.progress.ProgressCallback;

@ExtendWith(MockitoExtension.class)
public class PasswordExpirationWarningWorkerTest {

	@Mock
	private PasswordExpirationNotificationManager mockNotificationManager;

	@Mock
	private FeatureManager mockFeatureManager;

	@Mock
	private ProgressCallback mockCallback;

	@InjectMocks
	private PasswordExpirationWarningWorker worker;

	@Test
	public void testRun() throws Exception {
		when(mockFeatureManager.isFeatureEnabled(Feature.PASSWORD_EXPIRATION_WARNING)).thenReturn(true);
		when(mockNotificationManager.warnUsersOfPasswordExpiration(500)).thenReturn(1120);

		// call under test
		worker.run(mockCallback);

		verify(mockNotificationManager).warnUsersOfPasswordExpiration(500);
	}

	@Test
	public void testRunWithFeatureDisabled() throws Exception {
		when(mockFeatureManager.isFeatureEnabled(Feature.PASSWORD_EXPIRATION_WARNING)).thenReturn(false);

		// call under test
		worker.run(mockCallback);

		verifyNoInteractions(mockNotificationManager);
	}

	@Test
	public void testRunWithException() throws Exception {
		when(mockFeatureManager.isFeatureEnabled(Feature.PASSWORD_EXPIRATION_WARNING)).thenReturn(true);
		when(mockNotificationManager.warnUsersOfPasswordExpiration(500)).thenThrow(new RuntimeException("failure"));

		// call under test, the exception is logged and not propagated
		worker.run(mockCallback);

		verify(mockNotificationManager).warnUsersOfPasswordExpiration(500);
	}
}

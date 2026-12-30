package org.sagebionetworks.repo.manager.agent;

import java.util.regex.Pattern;

/**
 * Rewrites code interpreter tool output that reports an ended session or a missing attachment into
 * guidance the model can act on, so it tells the curator what happened instead of retrying. See
 * {@link CodeInterpreterSessionProvider} for why sessions end and attachments are lost.
 */
public final class CodeSessionErrors {

	/**
	 * Returned in place of the raw AgentCore error when the session has ended.
	 */
	public static final String SESSION_ENDED_MESSAGE = "Error: The code session for this chat has ended, and files "
			+ "attached earlier are gone. This is expected, not an outage. Do not retry in this turn. Ask the curator "
			+ "to send another message and attach again any files still needed.";

	/**
	 * Placed before tool output that reports a missing attachment.
	 */
	public static final String MISSING_ATTACHMENT_NOTE = "Note: A file under '"
			+ CodeInterpreterFileManager.ATTACHMENTS_DIRECTORY + "/' was not found. Attachments are lost when the code "
			+ "session ends. If the curator attached this file earlier, ask them to attach it again.";

	// AgentCore's ValidationException text, e.g. "Code interpreter session 01M9... is not active".
	private static final Pattern SESSION_NOT_ACTIVE = Pattern.compile("Code interpreter session \\S+ is not active");

	private static final Pattern MISSING_FILE = Pattern.compile("FILE_NOT_FOUND|FileNotFoundError|No such file or directory");

	private CodeSessionErrors() {
	}

	/**
	 * @param output The text a code interpreter tool would return to the model; may be null.
	 * @return {@link #SESSION_ENDED_MESSAGE} when the output reports an ended session; the output preceded by
	 *         {@link #MISSING_ATTACHMENT_NOTE} when it reports a missing attachment; otherwise the output
	 *         unchanged.
	 */
	public static String describe(String output) {
		if (output == null) {
			return null;
		}
		if (SESSION_NOT_ACTIVE.matcher(output).find()) {
			return SESSION_ENDED_MESSAGE;
		}
		if (MISSING_FILE.matcher(output).find()
				&& output.contains(CodeInterpreterFileManager.ATTACHMENTS_DIRECTORY + "/")) {
			// Placed first so that truncating a long output cannot remove it.
			return MISSING_ATTACHMENT_NOTE + "\n" + output;
		}
		return output;
	}
}

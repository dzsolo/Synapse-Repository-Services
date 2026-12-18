package org.sagebionetworks.repo.manager.agent;

import java.util.regex.Pattern;

/**
 * Rewrites code interpreter tool output that reports a failure the model cannot fix by retrying into
 * guidance it can act on, so the agent tells the curator what happened instead of retrying or
 * describing the failure as an infrastructure outage.
 * <p>
 * Two failures are recognized:
 * <ul>
 * <li>The code interpreter session has ended. AgentCore terminates a session a fixed time after it is
 * created, regardless of activity, and every later call against it fails (PLFM-10247).</li>
 * <li>A file under the {@link CodeInterpreterFileManager#ATTACHMENTS_DIRECTORY} is missing. Attachments are
 * staged only into the session that was current when they were attached, so they are absent from any
 * replacement session.</li>
 * </ul>
 */
public final class CodeSessionErrors {

	/**
	 * Returned in place of the raw AgentCore error when the session has ended.
	 */
	public static final String SESSION_ENDED_MESSAGE = "Error: The code interpreter session for this chat has ended. "
			+ "Code sessions have a fixed lifetime, and AgentCore deletes the session and every file in it, including "
			+ "attachments, when it ends. This is expected behavior, not an outage. Every further code step in this turn "
			+ "will fail the same way, so do not retry. Tell the curator that the code session ended and that files "
			+ "attached earlier are no longer available, and ask them to send another message, attaching again any files "
			+ "that are still needed, to continue.";

	/**
	 * Placed before tool output that reports a missing attachment.
	 */
	public static final String MISSING_ATTACHMENT_NOTE = "Note: A file under '"
			+ CodeInterpreterFileManager.ATTACHMENTS_DIRECTORY + "/' was not found. Attachments are not carried over when "
			+ "the code session is replaced, which happens when a session reaches the end of its lifetime. If the curator "
			+ "attached this file in an earlier message, ask them to attach it again.";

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

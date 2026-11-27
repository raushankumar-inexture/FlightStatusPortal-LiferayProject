package com.flight.audit;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.security.auth.AuthTokenUtil;
import com.liferay.portal.kernel.security.auth.PrincipalException;
import com.liferay.portal.kernel.servlet.PortalSessionContext;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.WebKeys;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Servlet filter that automatically audits requests to /o/ endpoints.
 * Creates audit entries for authentication, admin actions, and data modifications.
 */
@Component(
	property = {
		"after-filter=Virtual Host Filter", "dispatcher=REQUEST", "servlet-context-name=",
		"servlet-filter-name=Flight Audit Filter", "url-pattern=/*"
	},
	service = Filter.class,
	immediate = true
)
public class AuditFilter implements Filter {

	private static final Log _log = LogFactoryUtil.getLog(AuditFilter.class);

	@Reference
	private AuditStore _auditStore;

	@Reference
	private com.liferay.object.service.ObjectEntryLocalService _objectEntryLocalService;

	// Endpoints that should NOT be audited (read-only, high volume, etc.)
	private static final Set<String> EXCLUDED_PATHS = new HashSet<>(Arrays.asList(
		"/o/flight-live/aircraft",
		"/o/flight-feed/lookup",
		"/o/flight-feed/status",
		"/o/flight-feed/boards",
		"/o/flight-feed/boards/refresh",
		"/o/flight-boarding/seats",
		"/o/flight-boarding/passes",
		"/o/flight-boarding/booking",
		"/o/flight-boarding/check",
		"/o/flight-boarding/gate/lookup",
		"/o/flight-audit/events",
		"/o/flight-audit/export",
		"/o/flight-audit/options",
		"/o/headless-admin-user/v1.0/my-user-account",
		"/o/headless-delivery/v1.0/sites",
		"/o/v1.0/site-navigation-menus"
	));

	// Paths that are audited with specific action types
	private static final Set<String> AUDITED_PATHS = new HashSet<>(Arrays.asList(
		"/o/flight-auth/login",
		"/o/flight-auth/verify",
		"/o/flight-auth/logout-all",
		"/o/flight-auth/phone",
		"/o/flight-auth/signup-phone",
		"/o/flight-boarding/gate/board",
		"/o/flight-feed/sync",
		"/o/flight-feed/webhook"
	));

	@Override
	public void init(FilterConfig filterConfig) throws ServletException {
		_log.info("AuditFilter initialized");
	}

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {

		HttpServletRequest httpRequest = (HttpServletRequest) request;
		HttpServletResponse httpResponse = (HttpServletResponse) response;

		String requestUri = httpRequest.getRequestURI();
		String method = httpRequest.getMethod();

		// Skip GET, HEAD, OPTIONS requests (read-only)
		if ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method)) {
			chain.doFilter(request, response);
			return;
		}

		// Login and code checks are written by flight-auth itself (it knows who the person is): skip them here
		if (requestUri.equals("/o/flight-auth/login") || requestUri.equals("/o/flight-auth/verify")) {
			chain.doFilter(request, response);
			return;
		}

		// Skip excluded paths
		if (isExcluded(requestUri)) {
			chain.doFilter(request, response);
			return;
		}

		// Skip if not under /o/
		if (!requestUri.startsWith("/o/")) {
			chain.doFilter(request, response);
			return;
		}

		// Capture request info for audit
		String ipAddress = getClientIpAddress(httpRequest);
		String sessionId = httpRequest.getSession(false) != null ? httpRequest.getSession().getId() : null;
		String userAgent = httpRequest.getHeader("User-Agent");
		String requestId = httpRequest.getHeader("X-Request-ID");

		// Get current user
		User user = getCurrentUser(httpRequest);

		// Determine audit action based on path
		String action = determineAction(requestUri, method);
		if (action == null) {
			// Generic CRUD audit for /c/ endpoints
			action = determineCrudAction(requestUri, method);
		}

		if (action == null) {
			chain.doFilter(request, response);
			return;
		}

		// Prepare audit entry
		AuditContext auditContext = new AuditContext();
		auditContext.requestUri = requestUri;
		auditContext.method = method;
		auditContext.action = action;
		auditContext.ipAddress = ipAddress;
		auditContext.sessionId = sessionId;
		auditContext.userAgent = userAgent;
		auditContext.requestId = requestId;
		auditContext.user = user;

		HttpServletRequest forward = httpRequest;

		// Read the body once (the real handler still gets it) to see which fields were sent
		if (shouldCaptureBody(method, requestUri)) {
			try {
				byte[] bytes = httpRequest.getInputStream().readAllBytes();
				auditContext.requestBody = (bytes.length > 1024 * 1024) ? "" : new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
				forward = new BodyRequest(httpRequest, bytes);
			}
			catch (Exception e) {
				_log.error("Could not read the request body for the audit log", e);
			}
		}

		// Remember how the record looked before an edit or delete
		if ((action.endsWith("_update") || action.endsWith("_delete")) && requestUri.startsWith("/o/c/")) {
			try {
				String id = extractRecordId(requestUri, action);

				if (!id.isEmpty()) {
					com.liferay.object.model.ObjectEntry old = _objectEntryLocalService.fetchObjectEntry(Long.parseLong(id));

					if (old != null) {
						auditContext.before = new java.util.HashMap<>(old.getValues());
					}
				}
			}
			catch (Exception e) {
				_log.warn("Could not read the old values for the audit log", e);
			}
		}

		// Execute the request
		try {
			chain.doFilter(forward, response);

			// Determine result based on response status
			auditContext.result = getResultFromStatus(httpResponse.getStatus());
			if (httpResponse.getStatus() >= 400) {
				auditContext.errorMessage = "HTTP " + httpResponse.getStatus();
			}
		} catch (Exception e) {
			auditContext.result = AuditConstants.Result.FAILURE;
			auditContext.errorMessage = e.getMessage();
			throw e;
		} finally {
			// Write audit entry asynchronously to not block the response
			writeAuditAsync(auditContext);
		}
	}

	@Override
	public void destroy() {
		_log.info("AuditFilter destroyed");
	}

	private boolean isExcluded(String requestUri) {
		for (String excluded : EXCLUDED_PATHS) {
			if (requestUri.startsWith(excluded)) {
				return true;
			}
		}
		return false;
	}

	private String determineAction(String requestUri, String method) {
		// Specific endpoint mappings
		if ("/o/flight-auth/login".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.LOGIN;
		}
		if ("/o/flight-auth/verify".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.LOGIN; // Verify is part of login flow
		}
		if ("/o/flight-auth/logout-all".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.LOGOUT_ALL;
		}
		if ("/o/flight-auth/phone".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.PHONE_CHANGE;
		}
		if ("/o/flight-auth/signup-phone".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.PHONE_CHANGE;
		}
		if ("/o/flight-boarding/gate/board".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.GATE_BOARD;
		}
		if ("/o/flight-feed/sync".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.FEED_SYNC;
		}
		if ("/o/flight-feed/webhook".equals(requestUri) && "POST".equalsIgnoreCase(method)) {
			return AuditConstants.Action.FEED_WEBHOOK;
		}
		return null;
	}

	private String determineCrudAction(String requestUri, String method) {
		// Pattern: /o/c/{objectName}/... or /o/c/{objectName}/scopes/{siteId}/...
		if (!requestUri.startsWith("/o/c/")) {
			return null;
		}

		String path = requestUri.substring(5); // Remove "/o/c/"
		String[] parts = path.split("/");

		if (parts.length < 2) {
			return null;
		}

		String objectName = parts[0]; // e.g., "flights", "bookings", "airports"
		String actionType = parts.length > 1 ? parts[1] : "";

		// Check if it's a scope path
		if ("scopes".equals(actionType) && parts.length >= 3) {
			actionType = parts.length > 3 ? parts[3] : "";
		}

		// Map object name to record type
		String recordType = AuditConstants.RecordType.FLIGHT;
		switch (objectName) {
			case "flights": recordType = AuditConstants.RecordType.FLIGHT; break;
			case "bookings": recordType = AuditConstants.RecordType.BOOKING; break;
			case "boardingpasses": recordType = AuditConstants.RecordType.BOARDING_PASS; break;
			case "airports": recordType = AuditConstants.RecordType.AIRPORT; break;
			case "gates": recordType = AuditConstants.RecordType.GATE; break;
			case "notices": recordType = AuditConstants.RecordType.NOTICE; break;
			case "airportguides": recordType = AuditConstants.RecordType.AIRPORT_GUIDE; break;
			case "airportterminals": recordType = AuditConstants.RecordType.TERMINAL; break;
			case "pickuppoints": recordType = AuditConstants.RecordType.PICKUP_POINT; break;
			case "assistanceoptions": recordType = AuditConstants.RecordType.HELP_OPTION; break;
			case "assistancerequests": recordType = AuditConstants.RecordType.ASSISTANCE_REQUEST; break;
			case "seatreservations": recordType = AuditConstants.RecordType.SEAT_RESERVATION; break;
			default: recordType = objectName.substring(0, 1).toUpperCase() + objectName.substring(1);
		}

		// Determine action based on HTTP method and path
		String action;
		if ("POST".equalsIgnoreCase(method)) {
			if (actionType.isEmpty() || "scopes".equals(actionType)) {
				action = "create";
			} else {
				return null; // Not a create
			}
		} else if ("PATCH".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method)) {
			if (isNumeric(actionType)) {
				action = "update";
			} else {
				return null;
			}
		} else if ("DELETE".equalsIgnoreCase(method)) {
			if (isNumeric(actionType)) {
				action = "delete";
			} else {
				return null;
			}
		} else {
			return null;
		}

		return recordType.toLowerCase() + "_" + action;
	}

	private boolean isNumeric(String str) {
		if (str == null || str.isEmpty()) return false;
		try {
			Long.parseLong(str);
			return true;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private boolean shouldCaptureBody(String method, String requestUri) {
		return ("POST".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method))
			&& !requestUri.contains("/flight-auth/login") // Don't log passwords
			&& !requestUri.contains("/flight-auth/verify") // Don't log codes
			&& !requestUri.contains("/flight-auth/phone"); // Don't log phone numbers in body
	}

	private String captureRequestBody(HttpServletRequest request) {
		try {
			byte[] bytes = request.getInputStream().readAllBytes();
			if (bytes.length > 1024 * 1024) { // 1MB limit
				return "[BODY TOO LARGE: " + bytes.length + " bytes]";
			}
			return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
		} catch (Exception e) {
			return "[BODY CAPTURE FAILED: " + e.getMessage() + "]";
		}
	}

	private String getResultFromStatus(int status) {
		if (status >= 200 && status < 300) {
			return AuditConstants.Result.SUCCESS;
		} else if (status == 401) {
			return AuditConstants.Result.UNAUTHORIZED;
		} else if (status == 403) {
			return AuditConstants.Result.FORBIDDEN;
		} else if (status == 404) {
			return AuditConstants.Result.NOT_FOUND;
		} else if (status >= 400 && status < 500) {
			return AuditConstants.Result.VALIDATION_ERROR;
		} else {
			return AuditConstants.Result.FAILURE;
		}
	}

	private User getCurrentUser(HttpServletRequest request) {
		try {
			HttpSession session = PortalSessionContext.get(request.getSession().getId());
			if (session == null) {
				return null;
			}
			Object userId = session.getAttribute("USER_ID");
			if (userId == null) {
				return null;
			}
			long id = Long.parseLong(String.valueOf(userId));
			User user = com.liferay.portal.kernel.service.UserLocalServiceUtil.fetchUser(id);
			return ((user != null) && !user.isGuestUser() && user.isActive()) ? user : null;
		} catch (Exception e) {
			return null;
		}
	}

	private String getClientIpAddress(HttpServletRequest request) {
		String ip = request.getHeader("X-Forwarded-For");
		if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
			ip = request.getHeader("X-Real-IP");
		}
		if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
			ip = request.getRemoteAddr();
		}
		// Take first IP if multiple
		if (ip != null && ip.contains(",")) {
			ip = ip.split(",")[0].trim();
		}
		return ip;
	}

	private void writeAuditAsync(AuditContext context) {
		// Write asynchronously to not block the response thread
		new Thread(() -> {
			try {
				String category = AuditConstants.getCategoryForAction(context.action);
				String recordId = extractRecordId(context.requestUri, context.action);
				String recordLabel = (context.before != null) ? labelOf(context.before) : "";

				if (recordLabel.isEmpty()) {
					recordLabel = extractRecordLabel(context.requestBody, context.action);
				}

				String summary = buildSummary(context, recordLabel);
				String changes = describeChanges(context);

				_auditStore.write(
					context.user,
					category,
					context.action,
					extractRecordType(context.action),
					recordId,
					recordLabel,
					summary,
					context.result,
					changes,
					context.ipAddress,
					context.sessionId,
					context.requestId,
					context.userAgent,
					context.errorMessage
				);
			} catch (Exception e) {
				_log.error("Failed to write audit entry for " + context.action, e);
			}
		}, "AuditWriter-" + context.action).start();
	}

	private String extractRecordId(String requestUri, String action) {
		// Try to extract ID from URI
		String[] parts = requestUri.split("/");
		for (int i = parts.length - 1; i >= 0; i--) {
			if (isNumeric(parts[i])) {
				return parts[i];
			}
		}
		return "";
	}

	private String extractRecordLabel(String requestBody, String action) {
		if (requestBody == null || requestBody.isEmpty()) {
			return "";
		}
		try {
			com.liferay.portal.kernel.json.JSONObject json = com.liferay.portal.kernel.json.JSONFactoryUtil.createJSONObject(requestBody);
			// Try common label fields
			for (String field : new String[]{"name", "title", "code", "pnr", "flightNumber", "message", "gateNumber", "label"}) {
				if (json.has(field) && !json.isNull(field)) {
					return json.getString(field);
				}
			}
		} catch (Exception e) {
			// Ignore
		}
		return "";
	}

	private String extractRecordType(String action) {
		if (action == null) return "";
		int underscore = action.indexOf('_');
		if (underscore > 0) {
			String type = action.substring(0, underscore);
			return type.substring(0, 1).toUpperCase() + type.substring(1);
		}
		return "";
	}

	private String buildSummary(AuditContext context, String recordLabel) {
		StringBuilder sb = new StringBuilder();
		sb.append(AuditConstants.getActionLabel(context.action));
		if (context.user != null) {
			sb.append(" by ").append(context.user.getFullName());
		} else {
			sb.append(" by anonymous");
		}
		if (recordLabel != null && !recordLabel.isEmpty()) {
			sb.append(" (").append(recordLabel).append(")");
		}
		return sb.toString();
	}


	/** The words that name a record: the first of these fields that has a value. */
	private static String labelOf(java.util.Map<String, ? extends Object> values) {
		for (String key : new String[] {"flightNumber", "pnr", "gateNumber", "code", "title", "name", "label", "message"}) {
			String text = norm(values.get(key));

			if (!text.isEmpty()) {
				return text;
			}
		}

		return "";
	}

	/** Old value to new value for an edit, or the main fields of a new record. Never the raw request body. */
	private String describeChanges(AuditContext context) {
		if ((context.requestBody == null) || context.requestBody.isEmpty() || context.action.endsWith("_delete")) {
			return "";
		}

		try {
			com.liferay.portal.kernel.json.JSONObject now = com.liferay.portal.kernel.json.JSONFactoryUtil.createJSONObject(context.requestBody);
			StringBuilder out = new StringBuilder();
			boolean update = context.action.endsWith("_update");

			for (java.util.Iterator<String> keys = now.keys(); keys.hasNext();) {
				String key = keys.next();

				if (IGNORED_FIELDS.contains(key)) {
					continue;
				}

				String after = norm(now.get(key));
				String old = update && (context.before != null) ? norm(context.before.get(key)) : "";

				if (update ? after.equals(old) : after.isEmpty()) {
					continue;
				}

				if (out.length() > 0) {
					out.append("; ");
				}

				out.append(human(key)).append(": ");

				if (update) {
					out.append(show(old.isEmpty() ? "-" : old)).append(" → ");
				}

				out.append(show(after.isEmpty() ? "-" : after));
			}

			return (out.length() == 0) ? (update ? "No field changed" : "") : out.toString();
		}
		catch (Exception e) {
			return "";
		}
	}

	private static final java.util.List<String> IGNORED_FIELDS = Arrays.asList(
		"id", "dateCreated", "dateModified", "creator", "status", "actions", "scopeKey", "externalReferenceCode",
		"siteId", "r_creator", "keywords", "taxonomyCategoryBriefs");

	/** A value as plain text that can be compared: choice keys, numbers and dates look the same on both sides. */
	private static String norm(Object value) {
		if (value == null) {
			return "";
		}

		if (value instanceof com.liferay.portal.kernel.json.JSONObject) {
			com.liferay.portal.kernel.json.JSONObject object = (com.liferay.portal.kernel.json.JSONObject)value;

			if (object.has("key")) {
				return object.getString("key");
			}

			return object.has("id") ? object.getString("id") : object.toString();
		}

		if (value instanceof java.util.Date) {
			return iso(((java.util.Date)value).getTime());
		}

		String text = value.toString().trim();

		if (text.matches("\\d{4}-\\d\\d-\\d\\d[T ].*")) {
			try {
				return iso(java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli());
			}
			catch (Exception e) {
				return text;
			}
		}

		if ((value instanceof Number) || text.matches("-?\\d+(\\.\\d+)?")) {
			try {
				return new java.math.BigDecimal(text).stripTrailingZeros().toPlainString();
			}
			catch (NumberFormatException e) {
				return text;
			}
		}

		return text;
	}

	private static String iso(long millis) {
		return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneId.of("UTC")).format(
			java.time.Instant.ofEpochMilli(millis));
	}

	/** A value for people to read: dates in the server's time zone, long texts cut. */
	private static String show(String text) {
		if (text.matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z")) {
			return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", java.util.Locale.ENGLISH).withZone(
				java.time.ZoneId.systemDefault()).format(java.time.Instant.parse(text));
		}

		return (text.length() > 70) ? text.substring(0, 69) + "…" : text;
	}

	/** delayMinutes becomes "Delay minutes"; r_originAirport_c_airportId becomes "Origin airport". */
	private static String human(String key) {
		String name = key;

		if (name.startsWith("r_") && name.contains("_c_")) {
			name = name.substring(2, name.indexOf("_c_"));
		}

		String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').toLowerCase(java.util.Locale.ENGLISH);

		return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
	}

	/** The request with its body read once already, so the real handler can still read it. */
	private static class BodyRequest extends jakarta.servlet.http.HttpServletRequestWrapper {

		BodyRequest(HttpServletRequest request, byte[] bytes) {
			super(request);

			_bytes = bytes;
		}

		@Override
		public jakarta.servlet.ServletInputStream getInputStream() {
			java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(_bytes);

			return new jakarta.servlet.ServletInputStream() {

				@Override
				public int read() {
					return in.read();
				}

				@Override
				public int read(byte[] buffer, int off, int len) {
					return in.read(buffer, off, len);
				}

				@Override
				public boolean isFinished() {
					return in.available() == 0;
				}

				@Override
				public boolean isReady() {
					return true;
				}

				@Override
				public void setReadListener(jakarta.servlet.ReadListener listener) {
				}

			};
		}

		@Override
		public java.io.BufferedReader getReader() {
			return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
		}

		private final byte[] _bytes;

	}

	private static class AuditContext {
		String requestUri;
		String method;
		String action;
		String ipAddress;
		String sessionId;
		String userAgent;
		String requestId;
		User user;
		String requestBody;
		java.util.Map<String, java.io.Serializable> before;
		String result;
		String errorMessage;
		String recordLabel;
	}
}
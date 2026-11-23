package com.flight.audit;

import com.liferay.object.model.ObjectEntry;
import com.liferay.object.service.ObjectEntryLocalService;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.service.UserLocalServiceUtil;
import com.liferay.portal.kernel.util.PortalUtil;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * Records what administrators do: edits to flights, bookings, gates and the other Objects (through the Objects API the Admin
 * page uses), admin logins and failed admin logins, "Log out from all devices", gate-scan boarding and "Sync now".
 * It only watches: the request always goes on unchanged. Passwords, codes and tokens are never stored.
 */
@Component(
	immediate = true,
	property = {
		"after-filter=Virtual Host Filter", "dispatcher=REQUEST", "servlet-context-name=",
		"servlet-filter-name=Flight Audit Filter", "url-pattern=/*"
	},
	service = Filter.class
)
public class AuditFilter implements Filter {

	@Override
	public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain filterChain)
		throws IOException, jakarta.servlet.ServletException {

		HttpServletRequest request = (HttpServletRequest)servletRequest;
		HttpServletResponse response = (HttpServletResponse)servletResponse;

		Job job = null;
		HttpServletRequest forward = request;

		try {
			job = _plan(request);

			if ((job != null) && job.needBody) {
				byte[] bytes = request.getInputStream().readAllBytes();

				job.body = (bytes.length <= 1048576) ? new String(bytes, StandardCharsets.UTF_8) : "";
				forward = new BodyRequest(request, bytes);

				job.prepare(this);
			}
			else if (job != null) {
				job.prepare(this);
			}
		}
		catch (Exception exception) {
			_log.error("Could not prepare the audit entry", exception);

			if (forward == request) {
				job = null;
			}
		}

		filterChain.doFilter(forward, response);

		if (job != null) {
			try {
				job.finish(this, response.getStatus());
			}
			catch (Exception exception) {
				_log.error("Could not write the audit entry", exception);
			}
		}
	}

	/** Decides whether this request is one we record, and who did it. */
	private Job _plan(HttpServletRequest request) throws Exception {
		String uri = request.getRequestURI();
		String method = request.getMethod();

		if (!uri.startsWith("/o/") || "GET".equals(method) || "OPTIONS".equals(method) || "HEAD".equals(method)) {
			return null;
		}

		String path = uri.substring(3);

		if (path.equals("flight-auth/login") && "POST".equals(method)) {
			Job job = new Job("login", request);

			job.needBody = true;

			return job;
		}

		User actor = _admin(request);

		if (actor == null) {
			return null;
		}

		if (path.equals("flight-auth/logout-all") && "POST".equals(method)) {
			return new Job("logout-all", request).actor(actor);
		}

		if (path.equals("flight-boarding/gate/board") && "POST".equals(method)) {
			return new Job("board", request).actor(actor);
		}

		if (path.equals("flight-feed/sync") && "POST".equals(method)) {
			return new Job("sync", request).actor(actor);
		}

		if (path.startsWith("c/")) {
			String[] parts = path.split("/");

			if ((parts.length < 2) || !_TYPES.containsKey(parts[1])) {
				return null;
			}

			Job job = null;

			if ("POST".equals(method) && (parts.length >= 3) && "scopes".equals(parts[2])) {
				job = new Job("create", request);
			}
			else if (("PATCH".equals(method) || "PUT".equals(method)) && (parts.length == 3) && _isNumber(parts[2])) {
				job = new Job("update", request);
			}
			else if ("DELETE".equals(method) && (parts.length == 3) && _isNumber(parts[2])) {
				job = new Job("delete", request);
			}

			if (job != null) {
				job.type = _TYPES.get(parts[1]);
				job.id = (parts.length == 3) ? Long.parseLong(parts[2]) : 0;
				job.needBody = !"delete".equals(job.kind);

				return job.actor(actor);
			}
		}

		return null;
	}

	/** The signed-in administrator of this request, or null. */
	private static User _admin(HttpServletRequest request) {
		try {
			long userId = 0;
			HttpSession session = request.getSession(false);

			if (session != null) {
				Object value = session.getAttribute("USER_ID");

				if (value != null) {
					userId = Long.parseLong(String.valueOf(value));
				}
			}

			if (userId == 0) {
				userId = PortalUtil.getUserId(request);
			}

			if (userId == 0) {
				return null;
			}

			User user = UserLocalServiceUtil.fetchUser(userId);

			if ((user == null) || user.isGuestUser() ||
				!UserLocalServiceUtil.hasRoleUser(user.getCompanyId(), "Administrator", user.getUserId(), true)) {

				return null;
			}

			return user;
		}
		catch (Exception exception) {
			return null;
		}
	}

	private static boolean _isNumber(String text) {
		return !text.isEmpty() && text.chars().allMatch(Character::isDigit);
	}

	/** One request that is being recorded. */
	private static class Job {

		Job(String kind, HttpServletRequest request) {
			this.kind = kind;
			this.ip = request.getRemoteAddr();
		}

		Job actor(User user) {
			this.user = user;

			return this;
		}

		/** Called before the request runs: remember how the record looked. */
		void prepare(AuditFilter filter) throws Exception {
			if ("login".equals(kind)) {
				String email = JSONFactoryUtil.createJSONObject(body).getString("email").trim().toLowerCase();

				User found = UserLocalServiceUtil.fetchUserByEmailAddress(PortalUtil.getDefaultCompanyId(), email);

				if ((found != null) &&
					UserLocalServiceUtil.hasRoleUser(found.getCompanyId(), "Administrator", found.getUserId(), true)) {

					user = found;
				}

				return;
			}

			if (("update".equals(kind) || "delete".equals(kind)) && (id > 0)) {
				ObjectEntry entry = filter._objectEntryLocalService.fetchObjectEntry(id);

				if (entry != null) {
					before = new HashMap<>(entry.getValues());
				}
			}
		}

		/** Called after the request ran: write the row. */
		void finish(AuditFilter filter, int status) throws Exception {
			boolean ok = (status >= 200) && (status < 300);
			String result = ok ? "Done" : ("Failed (HTTP " + status + ")");

			if ("login".equals(kind)) {
				if (user != null) {
					filter._store.write(
						user, ok ? "Admin login" : "Failed admin login", "Login", user.getEmailAddress(),
						ok ? "Signed in with email and password" : "Wrong email or password", result, ip);
				}

				return;
			}

			if ("logout-all".equals(kind)) {
				filter._store.write(user, "Logged out from all devices", "Account", user.getEmailAddress(),
					"Ended every session of this account", result, ip);

				return;
			}

			if ("board".equals(kind)) {
				filter._store.write(user, "Marked passenger as boarded", "Boarding pass", "Gate scan",
					"A boarding pass was marked as boarded at the gate", result, ip);

				return;
			}

			if ("sync".equals(kind)) {
				filter._store.write(user, "Ran Sync now", "Flight feed", "Live flight data",
					"Started a flight data sync by hand", result, ip);

				return;
			}

			JSONObject now = (body == null || body.isEmpty()) ? JSONFactoryUtil.createJSONObject() :
				JSONFactoryUtil.createJSONObject(body);

			if ("create".equals(kind)) {
				String label = filter._label(now);

				filter._store.write(user, "Created " + type, type, label, filter._listFields(now), result, ip);

				return;
			}

			if ("delete".equals(kind)) {
				String label = (before == null) ? "" : filter._label(before);

				filter._store.write(user, "Deleted " + type, type, label, "", result, ip);

				return;
			}

			String label = (before == null) ? ("#" + id) : filter._label(before);

			filter._store.write(user, "Edited " + type, type, label, filter._changes(before, now), result, ip);
		}

		final String kind;
		final String ip;
		boolean needBody;
		String body = "";
		String type = "";
		long id;
		User user;
		Map<String, Serializable> before;

	}

	/** The words that name a record: the first of these fields that has a value. */
	private String _label(Map<String, ? extends Object> values) {
		for (String key : _LABEL_FIELDS) {
			Object value = values.get(key);

			String text = _norm(value);

			if (!text.isEmpty()) {
				return text;
			}
		}

		return "";
	}

	private String _label(JSONObject values) {
		for (String key : _LABEL_FIELDS) {
			String text = values.has(key) ? _norm(values.get(key)) : "";

			if (!text.isEmpty()) {
				return text;
			}
		}

		return "";
	}

	/** A few of the new values of a created record. */
	private String _listFields(JSONObject now) {
		StringBuilder out = new StringBuilder();
		int count = 0;

		for (Iterator<String> keys = now.keys(); keys.hasNext() && (count < 6);) {
			String key = keys.next();

			String text = _norm(now.get(key));

			if (text.isEmpty() || _IGNORED.contains(key) || _LABEL_FIELDS.contains(key)) {
				continue;
			}

			out.append(count == 0 ? "" : "; ").append(_human(key)).append(": ").append(_show(text));
			count++;
		}

		return out.toString();
	}

	/** Old value to new value, only for the fields that really changed. */
	private String _changes(Map<String, Serializable> before, JSONObject now) {
		Map<String, String> changed = new LinkedHashMap<>();

		for (Iterator<String> keys = now.keys(); keys.hasNext();) {
			String key = keys.next();

			if (_IGNORED.contains(key)) {
				continue;
			}

			String after = _norm(now.get(key));
			String old = (before == null) ? "" : _norm(before.get(key));

			if (!after.equals(old)) {
				changed.put(key, ": " + _show(old.isEmpty() ? "-" : old) + " → " + _show(after.isEmpty() ? "-" : after));
			}
		}

		if (changed.isEmpty()) {
			return "No field changed";
		}

		StringBuilder out = new StringBuilder();

		for (Map.Entry<String, String> entry : changed.entrySet()) {
			if (out.length() > 0) {
				out.append("; ");
			}

			out.append(_human(entry.getKey())).append(entry.getValue());
		}

		return out.toString();
	}

	/** A value as plain text that can be compared: choice keys, numbers and dates look the same on both sides. */
	private String _norm(Object value) {
		if (value == null) {
			return "";
		}

		if (value instanceof JSONObject) {
			JSONObject object = (JSONObject)value;

			if (object.has("key")) {
				return object.getString("key");
			}

			if (object.has("id")) {
				return object.getString("id");
			}

			return object.toString();
		}

		if (value instanceof Date) {
			return _iso(((Date)value).getTime());
		}

		if (value instanceof Number) {
			try {
				return new BigDecimal(value.toString()).stripTrailingZeros().toPlainString();
			}
			catch (NumberFormatException numberFormatException) {
				return value.toString();
			}
		}

		String text = value.toString().trim();

		if (text.matches("\\d{4}-\\d\\d-\\d\\d[T ].*")) {
			try {
				return _iso(OffsetDateTime.parse(text).toInstant().toEpochMilli());
			}
			catch (Exception exception) {
				return text;
			}
		}

		if (text.matches("-?\\d+(\\.\\d+)?")) {
			try {
				return new BigDecimal(text).stripTrailingZeros().toPlainString();
			}
			catch (NumberFormatException numberFormatException) {
				return text;
			}
		}

		return text;
	}

	private static String _iso(long millis) {
		return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneId.of("UTC")).format(
			Instant.ofEpochMilli(millis));
	}

	/** A value for people to read: dates in the server's time zone, long texts cut. */
	private String _show(String text) {
		if (text.matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z")) {
			return DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH).withZone(ZoneId.systemDefault()).format(
				Instant.parse(text));
		}

		return (text.length() > 70) ? text.substring(0, 69) + "…" : text;
	}

	/** delayMinutes becomes "Delay minutes"; r_originAirport_c_airportId becomes "Origin airport". */
	private static String _human(String key) {
		String name = key;

		if (name.startsWith("r_") && name.contains("_c_")) {
			name = name.substring(2, name.indexOf("_c_"));
		}

		String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').toLowerCase(Locale.ENGLISH);

		return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
	}

	private static final List<String> _LABEL_FIELDS = Arrays.asList(
		"flightNumber", "pnr", "gateNumber", "code", "title", "name", "label", "message");

	private static final List<String> _IGNORED = Arrays.asList(
		"id", "dateCreated", "dateModified", "creator", "status", "actions", "scopeKey", "externalReferenceCode",
		"siteId", "r_creator", "keywords", "taxonomyCategoryBriefs");

	/** The Objects the Admin page edits (path name in the Objects API → name shown in the log). */
	private static final Map<String, String> _TYPES = new HashMap<>();

	static {
		_TYPES.put("flights", "Flight");
		_TYPES.put("bookings", "Booking");
		_TYPES.put("gates", "Gate");
		_TYPES.put("airports", "Airport");
		_TYPES.put("notices", "Notice");
		_TYPES.put("airportguides", "Airport guide entry");
		_TYPES.put("airportterminals", "Terminal");
		_TYPES.put("pickuppoints", "Pick-up point");
		_TYPES.put("assistancerequests", "Assistance request");
		_TYPES.put("assistanceoptions", "Help option");
		_TYPES.put("boardingpasses", "Boarding pass");
	}

	/** The request with its body read once already, so the real handler can still read it. */
	private static class BodyRequest extends HttpServletRequestWrapper {

		BodyRequest(HttpServletRequest request, byte[] bytes) {
			super(request);

			_bytes = bytes;
		}

		@Override
		public ServletInputStream getInputStream() {
			ByteArrayInputStream in = new ByteArrayInputStream(_bytes);

			return new ServletInputStream() {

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
				public void setReadListener(ReadListener listener) {
				}

			};
		}

		@Override
		public BufferedReader getReader() {
			return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
		}

		private final byte[] _bytes;

	}

	private static final Log _log = LogFactoryUtil.getLog(AuditFilter.class);

	@Reference
	private AuditStore _store;

	@Reference
	private ObjectEntryLocalService _objectEntryLocalService;

}

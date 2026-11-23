package com.flight.audit;

import com.liferay.object.model.ObjectEntry;
import com.liferay.portal.kernel.json.JSONArray;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.service.UserLocalServiceUtil;
import com.liferay.portal.kernel.util.PortalUtil;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.Map;
import java.util.Set;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.JaxrsWhiteboardConstants;

/** Read-only list of the audit log for administrators. Nobody can change or delete rows from here. */
@Component(
	property = {
		JaxrsWhiteboardConstants.JAX_RS_APPLICATION_BASE + "=/flight-audit",
		JaxrsWhiteboardConstants.JAX_RS_NAME + "=flight.Audit", "liferay.access.control.disable=true"
	},
	service = Application.class
)
public class AuditApplication extends Application {

	@Override
	public Set<Object> getSingletons() {
		return Collections.singleton(this);
	}

	@GET
	@Path("/events")
	@Produces(MediaType.APPLICATION_JSON)
	public Response events(@Context HttpServletRequest request, @QueryParam("limit") int limit) {
		try {
			if (!_isAdmin(request)) {
				return Response.status(403).entity("{\"error\":\"Administrators only\"}").build();
			}

			JSONArray out = JSONFactoryUtil.createJSONArray();

			for (ObjectEntry entry : _store.newest((limit > 0) ? Math.min(limit, 2000) : 500)) {
				Map<String, Serializable> v = _store.values(entry);
				Object time = v.get("eventTime");

				JSONObject row = JSONFactoryUtil.createJSONObject();

				row.put("id", entry.getObjectEntryId());
				row.put("time", (time instanceof Date) ? Instant.ofEpochMilli(((Date)time).getTime()).toString() :
					entry.getCreateDate().toInstant().toString());

				for (String key : new String[] {"actorName", "actorEmail", "action", "recordType", "recordLabel", "summary", "result", "ipAddress"}) {
					row.put(key, String.valueOf(v.get(key) == null ? "" : v.get(key)));
				}

				out.put(row);
			}

			return Response.ok(out.toString()).build();
		}
		catch (Exception exception) {
			_log.error("Could not read the audit log", exception);

			return Response.status(500).entity("{\"error\":\"Could not load the audit log\"}").build();
		}
	}

	private static boolean _isAdmin(HttpServletRequest request) {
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

			User user = (userId == 0) ? null : UserLocalServiceUtil.fetchUser(userId);

			return (user != null) && !user.isGuestUser() &&
				UserLocalServiceUtil.hasRoleUser(user.getCompanyId(), "Administrator", user.getUserId(), true);
		}
		catch (Exception exception) {
			return false;
		}
	}

	private static final Log _log = LogFactoryUtil.getLog(AuditApplication.class);

	@Reference
	private AuditStore _store;

}

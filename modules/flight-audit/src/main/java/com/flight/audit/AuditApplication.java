package com.flight.audit;

import com.liferay.portal.kernel.json.JSONArray;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.security.auth.AuthTokenUtil;
import com.liferay.portal.kernel.security.auth.PrincipalException;
import com.liferay.portal.kernel.servlet.PortalSessionContext;
import com.liferay.portal.kernel.service.UserLocalServiceUtil;
import com.liferay.portal.kernel.util.PortalUtil;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.JaxrsWhiteboardConstants;

import java.io.Serializable;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * REST API for the Flight Status Audit Log.
 * Provides endpoints for retrieving, searching, and exporting audit events.
 */
@Component(
	property = {
		JaxrsWhiteboardConstants.JAX_RS_APPLICATION_BASE + "=/flight-audit",
		JaxrsWhiteboardConstants.JAX_RS_NAME + "=flight.Audit",
		"liferay.access.control.disable=true"
	},
	service = Application.class
)
public class AuditApplication extends Application {

	@Reference
	private AuditStore _auditStore;

	@Override
	public Set<Object> getSingletons() {
		return java.util.Collections.singleton(this);
	}

	/**
	 * Get audit events with search, filters, sorting, and pagination.
	 * Query parameters:
	 * - page: page number (0-based)
	 * - pageSize: items per page (default 50, max 2000)
	 * - category: filter by category (auth, user, flight, gate, booking, admin)
	 * - action: filter by action
	 * - result: filter by result (success, failure, unauthorized, etc.)
	 * - actorUserId: filter by actor user ID
	 * - recordType: filter by record type
	 * - recordId: filter by record ID
	 * - startTime: filter by start time (millis since epoch)
	 * - endTime: filter by end time (millis since epoch)
	 * - search: free text search in summary, details, actor name/email, record label
	 * - sortBy: field to sort by (default: eventTime)
	 * - sortDir: sort direction (asc/desc, default: desc)
	 */
	@GET
	@Path("/events")
	@Produces(MediaType.APPLICATION_JSON)
	public Response events(
		@Context HttpServletRequest request,
		@QueryParam("page") Integer page,
		@QueryParam("pageSize") Integer pageSize,
		@QueryParam("category") String category,
		@QueryParam("action") String action,
		@QueryParam("result") String result,
		@QueryParam("actorUserId") Long actorUserId,
		@QueryParam("recordType") String recordType,
		@QueryParam("recordId") String recordId,
		@QueryParam("startTime") Long startTime,
		@QueryParam("endTime") Long endTime,
		@QueryParam("search") String search,
		@QueryParam("sortBy") String sortBy,
		@QueryParam("sortDir") String sortDir
	) {
		try {
			User admin = getAdmin(request);
			if (admin == null) {
				return unauthorized();
			}

			AuditStore.AuditSearchCriteria criteria = new AuditStore.AuditSearchCriteria();
			criteria.setPage(page != null ? page : 0);
			criteria.setPageSize(pageSize != null ? pageSize : 50);
			criteria.setCategory(category);
			criteria.setAction(action);
			criteria.setResult(result);
			criteria.setActorUserId(actorUserId != null ? actorUserId : 0);
			criteria.setRecordType(recordType);
			criteria.setRecordId(recordId);
			criteria.setStartTime(startTime != null ? startTime : 0);
			criteria.setEndTime(endTime != null ? endTime : 0);
			criteria.setSearchText(search);
			criteria.setSortBy(sortBy != null ? sortBy : "eventTime");
			criteria.setSortDir(sortDir != null ? sortDir : "desc");

			AuditStore.AuditSearchResult resultData = _auditStore.search(criteria);

			JSONObject response = JSONFactoryUtil.createJSONObject();
			JSONArray eventsArray = JSONFactoryUtil.createJSONArray();

			for (AuditEvent event : resultData.getEvents()) {
				eventsArray.put(event.toJSON());
			}

			response.put("events", eventsArray);
			response.put("totalCount", resultData.getTotalCount());
			response.put("page", criteria.getPage());
			response.put("pageSize", criteria.getPageSize());
			response.put("totalPages", resultData.getTotalPages(criteria.getPageSize()));
			response.put("hasNext", criteria.getPage() < resultData.getTotalPages(criteria.getPageSize()) - 1);
			response.put("hasPrevious", criteria.getPage() > 0);

			return Response.ok(response.toString()).build();
		} catch (Exception e) {
			return serverError("Could not retrieve audit events: " + e.getMessage());
		}
	}

	/**
	 * Get filter options (distinct values for dropdowns).
	 */
	@GET
	@Path("/options")
	@Produces(MediaType.APPLICATION_JSON)
	public Response options(@Context HttpServletRequest request) {
		try {
			User admin = getAdmin(request);
			if (admin == null) {
				return unauthorized();
			}

			Map<String, List<String>> options = _auditStore.getFilterOptions();

			JSONObject response = JSONFactoryUtil.createJSONObject();
			for (Map.Entry<String, List<String>> entry : options.entrySet()) {
				JSONArray array = JSONFactoryUtil.createJSONArray();
				for (String value : entry.getValue()) {
					array.put(value);
				}
				response.put(entry.getKey(), array);
			}

			// Add action categories
			JSONArray categoriesArray = JSONFactoryUtil.createJSONArray();
			for (AuditConstants.ActionCategory cat : AuditConstants.ALL_CATEGORIES) {
				JSONObject catJson = JSONFactoryUtil.createJSONObject();
				catJson.put("id", cat.id);
				catJson.put("label", cat.label);
				JSONArray actionsArray = JSONFactoryUtil.createJSONArray();
				for (String action : cat.actions) {
					JSONObject actionJson = JSONFactoryUtil.createJSONObject();
					actionJson.put("value", action);
					actionJson.put("label", AuditConstants.getActionLabel(action));
					actionsArray.put(actionJson);
				}
				catJson.put("actions", actionsArray);
				categoriesArray.put(catJson);
			}
			response.put("categories", categoriesArray);

			return Response.ok(response.toString()).build();
		} catch (Exception e) {
			return serverError("Could not get filter options: " + e.getMessage());
		}
	}

	/**
	 * Export audit events to CSV.
	 */
	@GET
	@Path("/export")
	@Produces("text/csv")
	public Response export(
		@Context HttpServletRequest request,
		@QueryParam("category") String category,
		@QueryParam("action") String action,
		@QueryParam("result") String result,
		@QueryParam("actorUserId") Long actorUserId,
		@QueryParam("recordType") String recordType,
		@QueryParam("recordId") String recordId,
		@QueryParam("startTime") Long startTime,
		@QueryParam("endTime") Long endTime,
		@QueryParam("search") String search,
		@QueryParam("sortBy") String sortBy,
		@QueryParam("sortDir") String sortDir
	) {
		try {
			User admin = getAdmin(request);
			if (admin == null) {
				return unauthorized();
			}

			AuditStore.AuditSearchCriteria criteria = new AuditStore.AuditSearchCriteria();
			criteria.setCategory(category);
			criteria.setAction(action);
			criteria.setResult(result);
			criteria.setActorUserId(actorUserId != null ? actorUserId : 0);
			criteria.setRecordType(recordType);
			criteria.setRecordId(recordId);
			criteria.setStartTime(startTime != null ? startTime : 0);
			criteria.setEndTime(endTime != null ? endTime : 0);
			criteria.setSearchText(search);
			criteria.setSortBy(sortBy != null ? sortBy : "eventTime");
			criteria.setSortDir(sortDir != null ? sortDir : "desc");

			String csv = _auditStore.exportToCsv(criteria);

			String filename = "audit-log-" + new Date().toString().replaceAll("[^a-zA-Z0-9]", "-") + ".csv";

			return Response.ok(csv)
				.header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
				.header("Content-Type", "text/csv; charset=UTF-8")
				.build();
		} catch (Exception e) {
			return serverError("Could not export audit events: " + e.getMessage());
		}
	}

	/**
	 * Manually write a custom audit event (for application-specific events not covered by filter).
	 */
	@POST
	@Path("/write")
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public Response write(@Context HttpServletRequest request, String body) {
		try {
			User admin = getAdmin(request);
			if (admin == null) {
				return unauthorized();
			}

			try {
				AuthTokenUtil.checkCSRFToken(request, AuditApplication.class.getName());
			} catch (PrincipalException e) {
				return Response.status(403).entity("{\"error\":\"Please refresh the page and try again\"}").build();
			}

			JSONObject input = JSONFactoryUtil.createJSONObject(body);

			String category = input.getString("category");
			String action = input.getString("action");
			String recordType = input.has("recordType") ? input.getString("recordType") : "";
			String recordId = input.has("recordId") ? input.getString("recordId") : "";
			String recordLabel = input.has("recordLabel") ? input.getString("recordLabel") : "";
			String summary = input.getString("summary");
			String result = input.has("result") ? input.getString("result") : AuditConstants.Result.SUCCESS;
			String details = input.has("details") ? input.getString("details") : "";
			String errorMessage = input.has("errorMessage") ? input.getString("errorMessage") : "";

			_auditStore.write(admin, category, action, recordType, recordId, recordLabel, summary, result, details, null, null, null, null, errorMessage);

			return Response.ok("{\"success\":true}").build();
		} catch (Exception e) {
			return serverError("Could not write audit event: " + e.getMessage());
		}
	}

	private User getAdmin(HttpServletRequest request) {
		try {
			HttpSession session = PortalSessionContext.get(request.getSession().getId());
			if (session == null) {
				return null;
			}
			Object userId = session.getAttribute("USER_ID");
			if (userId == null) {
				return null;
			}
			User user = UserLocalServiceUtil.fetchUser(Long.parseLong(String.valueOf(userId)));
			if (user == null || user.isGuestUser() || !user.isActive()) {
				return null;
			}
			long companyId = PortalUtil.getDefaultCompanyId();
			return UserLocalServiceUtil.hasRoleUser(companyId, "Administrator", user.getUserId(), true) ? user : null;
		} catch (Exception e) {
			return null;
		}
	}

	private Response unauthorized() {
		return Response.status(403).entity("{\"error\":\"Administrators only\"}").build();
	}

	private Response serverError(String message) {
		JSONObject json = JSONFactoryUtil.createJSONObject();
		json.put("error", message);
		return Response.status(500).entity(json.toString()).build();
	}
}
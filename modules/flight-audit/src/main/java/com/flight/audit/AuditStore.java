package com.flight.audit;

import com.liferay.object.model.ObjectDefinition;
import com.liferay.object.model.ObjectEntry;
import com.liferay.object.service.ObjectDefinitionLocalService;
import com.liferay.object.service.ObjectEntryLocalService;
import com.liferay.portal.kernel.json.JSONArray;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.service.ServiceContext;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.Validator;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Stores and retrieves audit events using Liferay's Object framework.
 * Uses a custom object "C_AuditEvent" to persist audit data.
 */
@Component(service = AuditStore.class, immediate = true)
public class AuditStore {

	private static final Log _log = LogFactoryUtil.getLog(AuditStore.class);
	private static final String OBJECT_NAME = "C_AuditEvent";
	private static final int DEFAULT_PAGE_SIZE = 50;
	private static final int MAX_PAGE_SIZE = 2000;

	@Reference
	private ObjectDefinitionLocalService _objectDefinitionLocalService;

	@Reference
	private ObjectEntryLocalService _objectEntryLocalService;

	/**
	 * Writes a new audit event.
	 */
	public void write(User actor, String category, String action, String recordType, String recordId,
					  String recordLabel, String summary, String result, String details,
					  String ipAddress, String sessionId, String requestId, String userAgent, String errorMessage) {

		try {
			ObjectDefinition definition = getDefinition();
			if (definition == null) {
				_log.warn("Audit object definition not found, skipping audit write");
				return;
			}

			Map<String, Serializable> values = new HashMap<>();
			values.put("eventTime", new Date().getTime());
			values.put("category", category);
			values.put("action", action);
			values.put("result", Validator.isNull(result) ? AuditConstants.Result.SUCCESS : result);
			values.put("actorUserId", actor != null ? actor.getUserId() : 0);
			values.put("actorName", actor != null ? actor.getFullName() : "System");
			values.put("actorEmail", actor != null ? actor.getEmailAddress() : "");
			values.put("actorIpAddress", Validator.isNull(ipAddress) ? "" : ipAddress);
			values.put("recordType", Validator.isNull(recordType) ? "" : recordType);
			values.put("recordId", Validator.isNull(recordId) ? "" : recordId);
			values.put("recordLabel", Validator.isNull(recordLabel) ? "" : recordLabel);
			values.put("summary", Validator.isNull(summary) ? "" : summary);
			values.put("details", Validator.isNull(details) ? "" : details);
			values.put("sessionId", Validator.isNull(sessionId) ? "" : sessionId);
			values.put("requestId", Validator.isNull(requestId) ? "" : requestId);
			values.put("userAgent", Validator.isNull(userAgent) ? "" : userAgent);
			values.put("errorMessage", Validator.isNull(errorMessage) ? "" : errorMessage);

			ServiceContext serviceContext = new ServiceContext();
			serviceContext.setCompanyId(PortalUtil.getDefaultCompanyId());
			serviceContext.setScopeGroupId(0); // Global scope
			serviceContext.setUserId(actor != null ? actor.getUserId() : UserLocalServiceUtil.getDefaultUserId(PortalUtil.getDefaultCompanyId()));

			_objectEntryLocalService.addObjectEntry(
				0, serviceContext.getUserId(), definition.getObjectDefinitionId(), 0L, null, values, serviceContext);

		} catch (Exception e) {
			_log.error("Failed to write audit event: " + action, e);
		}
	}

	/**
	 * Simplified write for common cases.
	 */
	public void write(User actor, String category, String action, String recordType, String recordId,
					  String recordLabel, String summary) {
		write(actor, category, action, recordType, recordId, recordLabel, summary,
			  AuditConstants.Result.SUCCESS, null, null, null, null, null, null);
	}

	/**
	 * Write a failure audit event.
	 */
	public void writeFailure(User actor, String category, String action, String recordType, String recordId,
							 String recordLabel, String summary, String errorMessage, String ipAddress) {
		write(actor, category, action, recordType, recordId, recordLabel, summary,
			  AuditConstants.Result.FAILURE, null, ipAddress, null, null, null, errorMessage);
	}

	/**
	 * Get the newest audit events.
	 */
	public List<AuditEvent> newest(int limit) {
		try {
			ObjectDefinition definition = getDefinition();
			if (definition == null) {
				return new ArrayList<>();
			}

			List<ObjectEntry> entries = _objectEntryLocalService.getObjectEntries(
				0, definition.getObjectDefinitionId(), 0, Math.min(limit, MAX_PAGE_SIZE));

			return entries.stream()
				.map(this::toAuditEvent)
				.collect(Collectors.toList());
		} catch (Exception e) {
			_log.error("Failed to get newest audit events", e);
			return new ArrayList<>();
		}
	}

	/**
	 * Search audit events with filters and pagination.
	 */
	public AuditSearchResult search(AuditSearchCriteria criteria) {
		try {
			ObjectDefinition definition = getDefinition();
			if (definition == null) {
				return new AuditSearchResult(new ArrayList<>(), 0);
			}

			// Build dynamic query
			com.liferay.portal.kernel.dao.orm.DynamicQuery query = _objectEntryLocalService.dynamicQuery();
			query.addOrder(com.liferay.portal.kernel.dao.orm.OrderFactoryUtil.desc("eventTime"));

			// Apply filters
			if (Validator.isNotNull(criteria.getCategory())) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("category").eq(criteria.getCategory()));
			}
			if (Validator.isNotNull(criteria.getAction())) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("action").eq(criteria.getAction()));
			}
			if (Validator.isNotNull(criteria.getResult())) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("result").eq(criteria.getResult()));
			}
			if (criteria.getActorUserId() > 0) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("actorUserId").eq(criteria.getActorUserId()));
			}
			if (Validator.isNotNull(criteria.getRecordType())) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("recordType").eq(criteria.getRecordType()));
			}
			if (Validator.isNotNull(criteria.getRecordId())) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("recordId").eq(criteria.getRecordId()));
			}
			if (criteria.getStartTime() > 0) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("eventTime").ge(criteria.getStartTime()));
			}
			if (criteria.getEndTime() > 0) {
				query.add(com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("eventTime").le(criteria.getEndTime()));
			}
			if (Validator.isNotNull(criteria.getSearchText())) {
				String searchTerm = "%" + criteria.getSearchText().toLowerCase() + "%";
				com.liferay.portal.kernel.dao.orm.Criterion c1 = com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("summary").like(searchTerm);
				com.liferay.portal.kernel.dao.orm.Criterion c2 = com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("details").like(searchTerm);
				com.liferay.portal.kernel.dao.orm.Criterion c3 = com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("actorName").like(searchTerm);
				com.liferay.portal.kernel.dao.orm.Criterion c4 = com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("actorEmail").like(searchTerm);
				com.liferay.portal.kernel.dao.orm.Criterion c5 = com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil.forName("recordLabel").like(searchTerm);
				query.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.or(
					com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.or(
						com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.or(c1, c2), c3),
					com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.or(c4, c5)
				));
			}

			// Get total count
			long totalCount = _objectEntryLocalService.dynamicQueryCount(query);

			// Apply pagination
			int pageSize = criteria.getPageSize() > 0 ? Math.min(criteria.getPageSize(), MAX_PAGE_SIZE) : DEFAULT_PAGE_SIZE;
			int start = criteria.getPage() * pageSize;
			query.setLimit(start, pageSize);

			// Apply sorting
			if (Validator.isNotNull(criteria.getSortBy())) {
				boolean asc = "asc".equalsIgnoreCase(criteria.getSortDir());
				if (asc) {
					query.addOrder(com.liferay.portal.kernel.dao.orm.OrderFactoryUtil.asc(criteria.getSortBy()));
				} else {
					query.addOrder(com.liferay.portal.kernel.dao.orm.OrderFactoryUtil.desc(criteria.getSortBy()));
				}
			}

			List<ObjectEntry> entries = _objectEntryLocalService.dynamicQuery(query);

			List<AuditEvent> events = entries.stream()
				.map(this::toAuditEvent)
				.collect(Collectors.toList());

			return new AuditSearchResult(events, totalCount);
		} catch (Exception e) {
			_log.error("Failed to search audit events", e);
			return new AuditSearchResult(new ArrayList<>(), 0);
		}
	}

	/**
	 * Get distinct values for filter dropdowns.
	 */
	public Map<String, List<String>> getFilterOptions() {
		Map<String, List<String>> options = new HashMap<>();
		try {
			ObjectDefinition definition = getDefinition();
			if (definition == null) {
				return options;
			}

			// Categories
			options.put("categories", getDistinctValues(definition, "category"));
			// Actions
			options.put("actions", getDistinctValues(definition, "action"));
			// Results
			options.put("results", getDistinctValues(definition, "result"));
			// Record types
			options.put("recordTypes", getDistinctValues(definition, "recordType"));
		} catch (Exception e) {
			_log.error("Failed to get filter options", e);
		}
		return options;
	}

	private List<String> getDistinctValues(ObjectDefinition definition, String field) {
		try {
			com.liferay.portal.kernel.dao.orm.DynamicQuery query = _objectEntryLocalService.dynamicQuery();
			query.setProjection(com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil.property(field));
			query.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.isNotNull(field));
			query.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.ne(field, ""));

			List<Object> results = _objectEntryLocalService.dynamicQuery(query);
			return results.stream()
				.map(Object::toString)
				.distinct()
				.sorted()
				.collect(Collectors.toList());
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	/**
	 * Export audit events to CSV format.
	 */
	public String exportToCsv(AuditSearchCriteria criteria) {
		// Remove pagination for export
		criteria.setPageSize(MAX_PAGE_SIZE);
		criteria.setPage(0);

		AuditSearchResult result = search(criteria);
		StringBuilder csv = new StringBuilder();

		// Header
		csv.append("Event ID,Event Time,Category,Action,Result,Actor User ID,Actor Name,Actor Email,");
		csv.append("Actor IP,Record Type,Record ID,Record Label,Summary,Details,Session ID,Request ID,User Agent,Error Message\n");

		// Data rows
		for (AuditEvent event : result.getEvents()) {
			csv.append(escapeCsv(event.getEventId())).append(",");
			csv.append(escapeCsv(event.getEventTime() != null ? event.getEventTime().toString() : "")).append(",");
			csv.append(escapeCsv(event.getCategory())).append(",");
			csv.append(escapeCsv(event.getAction())).append(",");
			csv.append(escapeCsv(event.getResult())).append(",");
			csv.append(escapeCsv(event.getActorUserId())).append(",");
			csv.append(escapeCsv(event.getActorName())).append(",");
			csv.append(escapeCsv(event.getActorEmail())).append(",");
			csv.append(escapeCsv(event.getActorIpAddress())).append(",");
			csv.append(escapeCsv(event.getRecordType())).append(",");
			csv.append(escapeCsv(event.getRecordId())).append(",");
			csv.append(escapeCsv(event.getRecordLabel())).append(",");
			csv.append(escapeCsv(event.getSummary())).append(",");
			csv.append(escapeCsv(event.getDetails())).append(",");
			csv.append(escapeCsv(event.getSessionId())).append(",");
			csv.append(escapeCsv(event.getRequestId())).append(",");
			csv.append(escapeCsv(event.getUserAgent())).append(",");
			csv.append(escapeCsv(event.getErrorMessage())).append("\n");
		}

		return csv.toString();
	}

	private String escapeCsv(Object value) {
		if (value == null) return "";
		String str = value.toString();
		if (str.contains(",") || str.contains("\"") || str.contains("\n")) {
			return "\"" + str.replace("\"", "\"\"") + "\"";
		}
		return str;
	}

	private ObjectDefinition getDefinition() {
		try {
			return _objectDefinitionLocalService.getObjectDefinition(PortalUtil.getDefaultCompanyId(), OBJECT_NAME);
		} catch (Exception e) {
			return null;
		}
	}

	private AuditEvent toAuditEvent(ObjectEntry entry) {
		Map<String, Serializable> values = entry.getValues();
		AuditEvent event = AuditEvent.fromObjectEntry(values);
		event.setEventId(entry.getObjectEntryId());
		return event;
	}

	// Need to reference UserLocalServiceUtil
	private static com.liferay.portal.kernel.service.UserLocalServiceUtil UserLocalServiceUtil;

	// Criteria and result classes
	public static class AuditSearchCriteria {
		private String category;
		private String action;
		private String result;
		private long actorUserId = 0;
		private String recordType;
		private String recordId;
		private long startTime = 0;
		private long endTime = 0;
		private String searchText;
		private String sortBy = "eventTime";
		private String sortDir = "desc";
		private int page = 0;
		private int pageSize = DEFAULT_PAGE_SIZE;

		// Getters and setters
		public String getCategory() { return category; }
		public void setCategory(String category) { this.category = category; }
		public String getAction() { return action; }
		public void setAction(String action) { this.action = action; }
		public String getResult() { return result; }
		public void setResult(String result) { this.result = result; }
		public long getActorUserId() { return actorUserId; }
		public void setActorUserId(long actorUserId) { this.actorUserId = actorUserId; }
		public String getRecordType() { return recordType; }
		public void setRecordType(String recordType) { this.recordType = recordType; }
		public String getRecordId() { return recordId; }
		public void setRecordId(String recordId) { this.recordId = recordId; }
		public long getStartTime() { return startTime; }
		public void setStartTime(long startTime) { this.startTime = startTime; }
		public long getEndTime() { return endTime; }
		public void setEndTime(long endTime) { this.endTime = endTime; }
		public String getSearchText() { return searchText; }
		public void setSearchText(String searchText) { this.searchText = searchText; }
		public String getSortBy() { return sortBy; }
		public void setSortBy(String sortBy) { this.sortBy = sortBy; }
		public String getSortDir() { return sortDir; }
		public void setSortDir(String sortDir) { this.sortDir = sortDir; }
		public int getPage() { return page; }
		public void setPage(int page) { this.page = page; }
		public int getPageSize() { return pageSize; }
		public void setPageSize(int pageSize) { this.pageSize = pageSize; }
	}

	public static class AuditSearchResult {
		private final List<AuditEvent> events;
		private final long totalCount;

		public AuditSearchResult(List<AuditEvent> events, long totalCount) {
			this.events = events;
			this.totalCount = totalCount;
		}

		public List<AuditEvent> getEvents() { return events; }
		public long getTotalCount() { return totalCount; }
		public int getTotalPages(int pageSize) {
			return (int) Math.ceil((double) totalCount / pageSize);
		}
	}
}
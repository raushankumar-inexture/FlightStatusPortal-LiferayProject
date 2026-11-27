package com.flight.audit;

import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.model.User;

import java.io.Serializable;
import java.util.Date;
import java.util.Map;

/**
 * Represents a single audit event.
 */
public class AuditEvent implements Serializable {

	private static final long serialVersionUID = 1L;

	private long eventId;
	private Date eventTime;
	private String category;
	private String action;
	private String result;
	private long actorUserId;
	private String actorName;
	private String actorEmail;
	private String actorIpAddress;
	private String recordType;
	private String recordId;
	private String recordLabel;
	private String summary;
	private String details;
	private String sessionId;
	private String requestId;
	private String userAgent;
	private String errorMessage;

	public AuditEvent() {
		this.eventTime = new Date();
	}

	public AuditEvent(User actor, String category, String action, String recordType, String recordId, String recordLabel, String summary) {
		this();
		this.category = category;
		this.action = action;
		this.result = AuditConstants.Result.SUCCESS;
		this.recordType = recordType;
		this.recordId = recordId;
		this.recordLabel = recordLabel;
		this.summary = summary;
		if (actor != null) {
			this.actorUserId = actor.getUserId();
			this.actorName = actor.getFullName();
			this.actorEmail = actor.getEmailAddress();
		}
	}

	// Getters and setters
	public long getEventId() { return eventId; }
	public void setEventId(long eventId) { this.eventId = eventId; }

	public Date getEventTime() { return eventTime; }
	public void setEventTime(Date eventTime) { this.eventTime = eventTime; }

	public String getCategory() { return category; }
	public void setCategory(String category) { this.category = category; }

	public String getAction() { return action; }
	public void setAction(String action) { this.action = action; }

	public String getResult() { return result; }
	public void setResult(String result) { this.result = result; }

	public long getActorUserId() { return actorUserId; }
	public void setActorUserId(long actorUserId) { this.actorUserId = actorUserId; }

	public String getActorName() { return actorName; }
	public void setActorName(String actorName) { this.actorName = actorName; }

	public String getActorEmail() { return actorEmail; }
	public void setActorEmail(String actorEmail) { this.actorEmail = actorEmail; }

	public String getActorIpAddress() { return actorIpAddress; }
	public void setActorIpAddress(String actorIpAddress) { this.actorIpAddress = actorIpAddress; }

	public String getRecordType() { return recordType; }
	public void setRecordType(String recordType) { this.recordType = recordType; }

	public String getRecordId() { return recordId; }
	public void setRecordId(String recordId) { this.recordId = recordId; }

	public String getRecordLabel() { return recordLabel; }
	public void setRecordLabel(String recordLabel) { this.recordLabel = recordLabel; }

	public String getSummary() { return summary; }
	public void setSummary(String summary) { this.summary = summary; }

	public String getDetails() { return details; }
	public void setDetails(String details) { this.details = details; }

	public String getSessionId() { return sessionId; }
	public void setSessionId(String sessionId) { this.sessionId = sessionId; }

	public String getRequestId() { return requestId; }
	public void setRequestId(String requestId) { this.requestId = requestId; }

	public String getUserAgent() { return userAgent; }
	public void setUserAgent(String userAgent) { this.userAgent = userAgent; }

	public String getErrorMessage() { return errorMessage; }
	public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

	/** Convert to JSON for API responses */
	public JSONObject toJSON() {
		JSONObject json = JSONFactoryUtil.createJSONObject();
		json.put("eventId", eventId);
		json.put("eventTime", eventTime.getTime());
		json.put("category", category);
		json.put("action", action);
		json.put("result", result);
		json.put("actorUserId", actorUserId);
		json.put("actorName", actorName);
		json.put("actorEmail", actorEmail);
		json.put("actorIpAddress", actorIpAddress);
		json.put("recordType", recordType);
		json.put("recordId", recordId);
		json.put("recordLabel", recordLabel);
		json.put("summary", summary);
		json.put("details", details);
		json.put("sessionId", sessionId);
		json.put("requestId", requestId);
		json.put("userAgent", userAgent);
		json.put("errorMessage", errorMessage);
		return json;
	}

	/** Create from ObjectEntry values (for reading from Liferay Objects) */
	public static AuditEvent fromObjectEntry(Map<String, Serializable> values) {
		AuditEvent event = new AuditEvent();
		event.setEventId(Long.parseLong(String.valueOf(values.getOrDefault("eventId", 0))));
		event.setEventTime(new Date(Long.parseLong(String.valueOf(values.getOrDefault("eventTime", 0)))));
		event.setCategory(String.valueOf(values.getOrDefault("category", "")));
		event.setAction(String.valueOf(values.getOrDefault("action", "")));
		event.setResult(String.valueOf(values.getOrDefault("result", "")));
		event.setActorUserId(Long.parseLong(String.valueOf(values.getOrDefault("actorUserId", 0))));
		event.setActorName(String.valueOf(values.getOrDefault("actorName", "")));
		event.setActorEmail(String.valueOf(values.getOrDefault("actorEmail", "")));
		event.setActorIpAddress(String.valueOf(values.getOrDefault("actorIpAddress", "")));
		event.setRecordType(String.valueOf(values.getOrDefault("recordType", "")));
		event.setRecordId(String.valueOf(values.getOrDefault("recordId", "")));
		event.setRecordLabel(String.valueOf(values.getOrDefault("recordLabel", "")));
		event.setSummary(String.valueOf(values.getOrDefault("summary", "")));
		event.setDetails(String.valueOf(values.getOrDefault("details", "")));
		event.setSessionId(String.valueOf(values.getOrDefault("sessionId", "")));
		event.setRequestId(String.valueOf(values.getOrDefault("requestId", "")));
		event.setUserAgent(String.valueOf(values.getOrDefault("userAgent", "")));
		event.setErrorMessage(String.valueOf(values.getOrDefault("errorMessage", "")));
		return event;
	}

	/** Convert to Map for storing in Liferay Objects */
	public Map<String, Serializable> toMap() {
		Map<String, Serializable> map = new java.util.HashMap<>();
		map.put("eventId", eventId);
		map.put("eventTime", eventTime.getTime());
		map.put("category", category);
		map.put("action", action);
		map.put("result", result);
		map.put("actorUserId", actorUserId);
		map.put("actorName", actorName);
		map.put("actorEmail", actorEmail);
		map.put("actorIpAddress", actorIpAddress);
		map.put("recordType", recordType);
		map.put("recordId", recordId);
		map.put("recordLabel", recordLabel);
		map.put("summary", summary);
		map.put("details", details);
		map.put("sessionId", sessionId);
		map.put("requestId", requestId);
		map.put("userAgent", userAgent);
		map.put("errorMessage", errorMessage);
		return map;
	}

	/** Mask sensitive fields in details */
	public void maskSensitiveFields() {
		if (details != null) {
			for (String field : AuditConstants.SENSITIVE_FIELDS) {
				details = details.replaceAll("(?i)\"" + field + "\"\\s*:\\s*\"[^\"]*\"", "\"" + field + "\": \"***MASKED***\"");
			}
		}
	}
}
package com.flight.audit;

import com.liferay.object.model.ObjectDefinition;
import com.liferay.object.model.ObjectEntry;
import com.liferay.object.service.ObjectDefinitionLocalService;
import com.liferay.object.service.ObjectEntryLocalService;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.service.ServiceContext;
import com.liferay.portal.kernel.service.UserLocalServiceUtil;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.PropsKeys;
import com.liferay.portal.kernel.util.PropsUtil;

import java.io.InputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * Writes, reads and cleans the audit log (the AuditLog Object). Settings are in bundles/data/audit.properties:
 * AUDIT_SITE_ID (default 34157), AUDIT_KEEP_DAYS (default 90).
 */
@Component(service = AuditStore.class)
public class AuditStore {

	/** One new row in the log. Never put passwords, codes or tokens in the summary. */
	public void write(
		User actor, String action, String recordType, String recordLabel, String summary, String result, String ip) {

		try {
			Map<String, Serializable> values = new HashMap<>();

			values.put("eventTime", new Date());
			values.put("actorName", (actor == null) ? "" : actor.getFullName());
			values.put("actorEmail", (actor == null) ? "" : actor.getEmailAddress());
			values.put("action", _cut(action, 200));
			values.put("recordType", _cut(recordType, 200));
			values.put("recordLabel", _cut(recordLabel, 280));
			values.put("summary", _cut(summary, 4000));
			values.put("result", _cut(result, 200));
			values.put("ipAddress", _cut(ip, 80));

			long siteId = _siteId();
			long companyId = PortalUtil.getDefaultCompanyId();

			ServiceContext sc = new ServiceContext();

			sc.setCompanyId(companyId);
			sc.setScopeGroupId(siteId);

			long userId = (actor == null) ? UserLocalServiceUtil.getGuestUserId(companyId) : actor.getUserId();

			sc.setUserId(userId);

			_objectEntryLocalService.addObjectEntry(siteId, userId, _definition().getObjectDefinitionId(), 0L, null, values, sc);

			_cleanOnceADay(siteId);
		}
		catch (Exception exception) {
			_log.error("Could not write the audit log", exception);
		}
	}

	/** The newest rows first (at most max). */
	public List<ObjectEntry> newest(int max) throws Exception {
		List<ObjectEntry> all = new ArrayList<>();
		long siteId = _siteId();
		long definitionId = _definition().getObjectDefinitionId();
		int total = _objectEntryLocalService.getObjectEntriesCount(siteId, definitionId);

		int end = total;

		while ((all.size() < max) && (end > 0)) {
			int start = Math.max(0, end - 500);

			List<ObjectEntry> page = _objectEntryLocalService.getObjectEntries(siteId, definitionId, start, end);

			for (int i = page.size() - 1; (i >= 0) && (all.size() < max); i--) {
				all.add(page.get(i));
			}

			end = start;
		}

		return all;
	}

	public Map<String, Serializable> values(ObjectEntry entry) {
		return entry.getValues();
	}

	/** Old rows are removed once a day (rows are in time order, so the old ones are at the start). */
	private void _cleanOnceADay(long siteId) {
		long now = System.currentTimeMillis();

		if ((now - _lastClean) < 86400000L) {
			return;
		}

		_lastClean = now;

		new Thread(
			() -> {
				try {
					long cutoff = now - (_keepDays() * 86400000L);
					long definitionId = _definition().getObjectDefinitionId();
					int removed = 0;

					while (true) {
						List<ObjectEntry> page = _objectEntryLocalService.getObjectEntries(siteId, definitionId, 0, 200);

						boolean stop = page.isEmpty();

						for (ObjectEntry entry : page) {
							Object time = entry.getValues().get("eventTime");

							long at = (time instanceof Date) ? ((Date)time).getTime() : entry.getCreateDate().getTime();

							if (at >= cutoff) {
								stop = true;

								break;
							}

							_objectEntryLocalService.deleteObjectEntry(entry);
							removed++;
						}

						if (stop) {
							break;
						}
					}

					if (removed > 0) {
						_log.info("Audit log: removed " + removed + " old rows");
					}
				}
				catch (Exception exception) {
					_log.error("Could not clean the audit log", exception);
				}
			},
			"flight-audit-clean"
		).start();
	}

	private ObjectDefinition _definition() throws Exception {
		return _objectDefinitionLocalService.getObjectDefinition(PortalUtil.getDefaultCompanyId(), "C_AuditLog");
	}

	private long _siteId() {
		return Long.parseLong(_setting("AUDIT_SITE_ID", "34157"));
	}

	private long _keepDays() {
		try {
			return Math.max(1, Long.parseLong(_setting("AUDIT_KEEP_DAYS", "90")));
		}
		catch (NumberFormatException numberFormatException) {
			return 90;
		}
	}

	private static String _setting(String key, String fallback) {
		try {
			Path file = Paths.get(PropsUtil.get(PropsKeys.LIFERAY_HOME), "data", "audit.properties");

			if (Files.exists(file)) {
				Properties properties = new Properties();

				try (InputStream in = Files.newInputStream(file)) {
					properties.load(in);
				}

				return properties.getProperty(key, fallback).trim();
			}
		}
		catch (Exception exception) {
			_log.warn("Could not read audit.properties", exception);
		}

		return fallback;
	}

	private static String _cut(String text, int max) {
		if (text == null) {
			return "";
		}

		return (text.length() > max) ? text.substring(0, max - 1) + "…" : text;
	}

	private static final Log _log = LogFactoryUtil.getLog(AuditStore.class);

	private volatile long _lastClean;

	@Reference
	private ObjectDefinitionLocalService _objectDefinitionLocalService;

	@Reference
	private ObjectEntryLocalService _objectEntryLocalService;

}

package com.flight.audit;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Constants for the Flight Status Audit system.
 * Defines event types, actions, and result codes used across the application.
 */
public final class AuditConstants {

	private AuditConstants() {}

	/** Audit event categories */
	public static final class Category {
		public static final String AUTHENTICATION = "authentication";
		public static final String USER_MANAGEMENT = "user_management";
		public static final String FLIGHT_OPERATIONS = "flight_operations";
		public static final String GATE_OPERATIONS = "gate_operations";
		public static final String BOOKING_OPERATIONS = "booking_operations";
		public static final String ADMIN_ACTIONS = "admin_actions";
		public static final String SYSTEM = "system";
	}

	/** Audit actions */
	public static final class Action {
		// Authentication
		public static final String LOGIN = "login";
		public static final String LOGIN_FAILED = "login_failed";
		public static final String LOGOUT = "logout";
		public static final String LOGOUT_ALL = "logout_all";
		public static final String PASSWORD_CHANGE = "password_change";
		public static final String PHONE_CHANGE = "phone_change";
		public static final String PROFILE_UPDATE = "profile_update";

		// User management
		public static final String USER_CREATE = "user_create";
		public static final String USER_UPDATE = "user_update";
		public static final String USER_DELETE = "user_delete";
		public static final String USER_ROLE_CHANGE = "user_role_change";
		public static final String USER_ACTIVATE = "user_activate";
		public static final String USER_DEACTIVATE = "user_deactivate";

		// Flight operations
		public static final String FLIGHT_CREATE = "flight_create";
		public static final String FLIGHT_UPDATE = "flight_update";
		public static final String FLIGHT_DELETE = "flight_delete";
		public static final String FLIGHT_STATUS_CHANGE = "flight_status_change";
		public static final String FLIGHT_GATE_CHANGE = "flight_gate_change";
		public static final String FLIGHT_DELAY_UPDATE = "flight_delay_update";
		public static final String FLIGHT_FOLLOW = "flight_follow";
		public static final String FLIGHT_UNFOLLOW = "flight_unfollow";

		// Gate operations
		public static final String GATE_CREATE = "gate_create";
		public static final String GATE_UPDATE = "gate_update";
		public static final String GATE_DELETE = "gate_delete";
		public static final String GATE_BOARD = "gate_board"; // Boarding pass scan

		// Booking operations
		public static final String BOOKING_CREATE = "booking_create";
		public static final String BOOKING_UPDATE = "booking_update";
		public static final String BOOKING_DELETE = "booking_delete";
		public static final String BOOKING_CHECK_IN = "booking_check_in";
		public static final String BOOKING_CANCEL = "booking_cancel";

		// Admin actions
		public static final String AIRPORT_CREATE = "airport_create";
		public static final String AIRPORT_UPDATE = "airport_update";
		public static final String AIRPORT_DELETE = "airport_delete";
		public static final String NOTICE_CREATE = "notice_create";
		public static final String NOTICE_UPDATE = "notice_update";
		public static final String NOTICE_DELETE = "notice_delete";
		public static final String GUIDE_CREATE = "guide_create";
		public static final String GUIDE_UPDATE = "guide_update";
		public static final String GUIDE_DELETE = "guide_delete";
		public static final String TERMINAL_CREATE = "terminal_create";
		public static final String TERMINAL_UPDATE = "terminal_update";
		public static final String TERMINAL_DELETE = "terminal_delete";
		public static final String PICKUP_CREATE = "pickup_create";
		public static final String PICKUP_UPDATE = "pickup_update";
		public static final String PICKUP_DELETE = "pickup_delete";
		public static final String HELP_OPTION_CREATE = "helpoption_create";
		public static final String HELP_OPTION_UPDATE = "helpoption_update";
		public static final String HELP_OPTION_DELETE = "helpoption_delete";
		public static final String ASSISTANCE_UPDATE = "assistance_update";
		public static final String FEED_SYNC = "feed_sync";
		public static final String FEED_WEBHOOK = "feed_webhook";
		public static final String BOARD_REFRESH = "board_refresh";

		// System
		public static final String ERROR = "error";
	}

	/** Result codes */
	public static final class Result {
		public static final String SUCCESS = "success";
		public static final String FAILURE = "failure";
		public static final String UNAUTHORIZED = "unauthorized";
		public static final String FORBIDDEN = "forbidden";
		public static final String NOT_FOUND = "not_found";
		public static final String VALIDATION_ERROR = "validation_error";
	}

	/** Record types for object-based auditing */
	public static final class RecordType {
		public static final String USER = "User";
		public static final String FLIGHT = "Flight";
		public static final String BOOKING = "Booking";
		public static final String BOARDING_PASS = "BoardingPass";
		public static final String AIRPORT = "Airport";
		public static final String GATE = "Gate";
		public static final String NOTICE = "Notice";
		public static final String AIRPORT_GUIDE = "AirportGuide";
		public static final String TERMINAL = "Terminal";
		public static final String PICKUP_POINT = "PickupPoint";
		public static final String HELP_OPTION = "HelpOption";
		public static final String ASSISTANCE_REQUEST = "AssistanceRequest";
		public static final String SEAT_RESERVATION = "SeatReservation";
	}

	/** Fields that should be masked in audit logs */
	public static final Set<String> SENSITIVE_FIELDS = Set.of(
		"password", "newPassword", "confirmPassword", "oldPassword",
		"code", "verificationCode", "token", "secret", "key",
		"phone", "mobile", "otp", "pin"
	);

	/** Action categories for filtering */
	public static final List<String> AUTH_ACTIONS = Arrays.asList(
		Action.LOGIN, Action.LOGIN_FAILED, Action.LOGOUT, Action.LOGOUT_ALL,
		Action.PASSWORD_CHANGE, Action.PHONE_CHANGE, Action.PROFILE_UPDATE
	);

	public static final List<String> USER_MGMT_ACTIONS = Arrays.asList(
		Action.USER_CREATE, Action.USER_UPDATE, Action.USER_DELETE,
		Action.USER_ROLE_CHANGE, Action.USER_ACTIVATE, Action.USER_DEACTIVATE
	);

	public static final List<String> FLIGHT_ACTIONS = Arrays.asList(
		Action.FLIGHT_CREATE, Action.FLIGHT_UPDATE, Action.FLIGHT_DELETE,
		Action.FLIGHT_STATUS_CHANGE, Action.FLIGHT_GATE_CHANGE,
		Action.FLIGHT_DELAY_UPDATE, Action.FLIGHT_FOLLOW, Action.FLIGHT_UNFOLLOW
	);

	public static final List<String> GATE_ACTIONS = Arrays.asList(
		Action.GATE_CREATE, Action.GATE_UPDATE, Action.GATE_DELETE,
		Action.GATE_BOARD
	);

	public static final List<String> BOOKING_ACTIONS = Arrays.asList(
		Action.BOOKING_CREATE, Action.BOOKING_UPDATE, Action.BOOKING_DELETE,
		Action.BOOKING_CHECK_IN, Action.BOOKING_CANCEL
	);

	public static final List<String> ADMIN_ACTIONS = Arrays.asList(
		Action.AIRPORT_CREATE, Action.AIRPORT_UPDATE, Action.AIRPORT_DELETE,
		Action.NOTICE_CREATE, Action.NOTICE_UPDATE, Action.NOTICE_DELETE,
		Action.GUIDE_CREATE, Action.GUIDE_UPDATE, Action.GUIDE_DELETE,
		Action.TERMINAL_CREATE, Action.TERMINAL_UPDATE, Action.TERMINAL_DELETE,
		Action.PICKUP_CREATE, Action.PICKUP_UPDATE, Action.PICKUP_DELETE,
		Action.HELP_OPTION_CREATE, Action.HELP_OPTION_UPDATE, Action.HELP_OPTION_DELETE,
		Action.ASSISTANCE_UPDATE, Action.FEED_SYNC, Action.FEED_WEBHOOK, Action.BOARD_REFRESH
	);

	/** All action categories for filter UI */
	public static final List<ActionCategory> ALL_CATEGORIES = Arrays.asList(
		new ActionCategory("auth", "Authentication", AUTH_ACTIONS),
		new ActionCategory("user", "User Management", USER_MGMT_ACTIONS),
		new ActionCategory("flight", "Flight Operations", FLIGHT_ACTIONS),
		new ActionCategory("gate", "Gate Operations", GATE_ACTIONS),
		new ActionCategory("booking", "Booking Operations", BOOKING_ACTIONS),
		new ActionCategory("admin", "Admin Actions", ADMIN_ACTIONS)
	);

	public static final class ActionCategory {
		public final String id;
		public final String label;
		public final List<String> actions;

		public ActionCategory(String id, String label, List<String> actions) {
			this.id = id;
			this.label = label;
			this.actions = actions;
		}

		public List<String> getActions() {
			return actions;
		}
	}

	/** Get category ID for an action */
	public static String getCategoryForAction(String action) {
		for (ActionCategory cat : ALL_CATEGORIES) {
			if (cat.actions.contains(action)) {
				return cat.id;
			}
		}
		return "other";
	}

	/** Get human-readable label for an action */
	public static String getActionLabel(String action) {
		return Arrays.stream(action.split("_"))
			.map(w -> w.substring(0, 1).toUpperCase() + w.substring(1))
			.collect(Collectors.joining(" "));
	}
}
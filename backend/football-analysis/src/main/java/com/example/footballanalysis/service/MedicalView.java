package com.example.footballanalysis.service;

import com.example.footballanalysis.model.db.user.UserRole;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.Optional;

/**
 * The hat the caller chose in the sidebar, for the sport medical checks of one request. A user who is a club admin of
 * one club and a coach in another acts in the one it chose: as coach it sees what its teams' clubs see, as club admin
 * what its own clubs see, and the other hat's clubs do not mix in.
 * <p>
 * The view only narrows: with {@code COACH} the club admin hat does not count, with {@code CLUB_ADMIN} the coach hat
 * does not, and with any other view neither does. The parent and the player's own account do not depend on it. So a
 * view the user does not have opens nothing, and it needs no check. Without a view (no request, or the parameter left
 * out) every hat counts, as before.
 */
public final class MedicalView {

    private static final String ATTRIBUTE = MedicalView.class.getName();

    private MedicalView() {
    }

    /** Records the view for the rest of the current request; {@code null} leaves every hat counting. */
    public static void set(UserRole view) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
        if (view == null) {
            attributes.removeAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        } else {
            attributes.setAttribute(ATTRIBUTE, view, RequestAttributes.SCOPE_REQUEST);
        }
    }

    public static Optional<UserRole> current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return Optional.empty();
        }
        return Optional.ofNullable((UserRole) attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST));
    }

    /** Whether this hat counts in the current view. */
    static boolean allows(UserRole hat) {
        return current().map(view -> view == hat).orElse(true);
    }
}

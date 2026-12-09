/*
 * Copyright (c) Contributors to the project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see http://www.gnu.org/licenses/.
 */
package nl.aerius.wui.place;

import com.google.web.bindery.event.shared.Event;

import nl.aerius.wui.command.Command;

/**
 * Command for one step of a place change, so the place is stored right after the place change command and before any other queued command.
 */
final class PlaceChangeStep extends Event<PlaceControllerImpl> implements Command<Event<?>> {
  static final Type<PlaceControllerImpl> TYPE = new Type<>();

  private final Runnable action;
  private boolean done;

  PlaceChangeStep(final Runnable action) {
    this.action = action;
  }

  void run() {
    if (!done) {
      done = true;
      action.run();
    }
  }

  @Override
  public Type<PlaceControllerImpl> getAssociatedType() {
    return TYPE;
  }

  @Override
  protected void dispatch(final PlaceControllerImpl handler) {
    run();
  }

  @Override
  public void setSilent(final boolean silent) {
    // Do nothing
  }

  @Override
  public boolean isSilent() {
    return true;
  }

  @Override
  public Event<?> getEvent() {
    return null;
  }
}

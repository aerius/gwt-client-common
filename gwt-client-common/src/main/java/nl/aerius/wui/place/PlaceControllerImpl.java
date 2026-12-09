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

import com.google.gwt.core.client.GWT;
import com.google.gwt.core.client.Scheduler;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.web.bindery.event.shared.EventBus;
import com.google.web.bindery.event.shared.binder.EventBinder;
import com.google.web.bindery.event.shared.binder.EventHandler;

import nl.aerius.wui.command.PlaceChangeCommand;
import nl.aerius.wui.command.PlaceChangeRequestCommand;

@Singleton
public class PlaceControllerImpl implements PlaceController {
  private final PlaceControllerImplEventBinder EVENT_BINDER = GWT.create(PlaceControllerImplEventBinder.class);

  interface PlaceControllerImplEventBinder extends EventBinder<PlaceControllerImpl> {}

  private final EventBus eventBus;
  private final PlaceResolver resolver;

  private Place previousPlace;
  private Place where;

  @Inject
  public PlaceControllerImpl(final EventBus eventBus, final PlaceResolver resolver) {
    this.eventBus = eventBus;
    this.resolver = resolver;

    EVENT_BINDER.bindEventHandlers(this, eventBus);
    eventBus.addHandler(PlaceChangeStep.TYPE, this);
  }

  @Override
  public Place getPlace() {
    return where;
  }

  @Override
  public Place getPreviousPlace() {
    return previousPlace == null ? null : previousPlace;
  }

  @EventHandler
  public void onPlaceChangeRequestCommand(final PlaceChangeRequestCommand c) {
    goTo(c.getValue());
  }

  @EventHandler
  public void onPlaceChangeCommand(final PlaceChangeCommand c) {
    previousPlace = getPlace();
  }

  @Override
  public void goTo(final Place place) {
    final Place current = getPlace();
    final boolean loud = place == null || current == null || !place.getClass().equals(current.getClass());

    goTo(place, !loud);
  }

  @Override
  public void goTo(final Place requested, final boolean silent) {
    final Place place = resolver.resolve(requested);
    final PlaceChangeCommand command = new PlaceChangeCommand(place, silent);
    final PlaceChangeStep change = new PlaceChangeStep(() -> {
      eventBus.fireEvent(command);
      eventBus.fireEvent(new PlaceChangeStep(() -> finish(command, place)));
    });

    eventBus.fireEvent(change);
    // Inside a running command the step above waits, so queue the place change here to keep its turn.
    change.run();
  }

  private void finish(final PlaceChangeCommand command, final Place place) {
    if (command.isRedirected()) {
      goTo(command.getRedirect());
      command.silence();
      return;
    }

    if (!command.isCancelled()) {
      where = place;
    }

    // Even fire if silent.
    if (command.isSilent() && !command.isCancelled()) {
      Scheduler.get().scheduleDeferred(() -> {
        GWT.log("Firing command's event: " + command.getEvent().getClass().getSimpleName());
        eventBus.fireEvent(command.getEvent());
      });
    }
  }
}

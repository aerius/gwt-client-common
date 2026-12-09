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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.gwt.core.shared.GWT;
import com.google.gwt.core.shared.GWTBridge;
import com.google.web.bindery.event.shared.EventBus;
import com.google.web.bindery.event.shared.binder.EventBinder;
import com.google.web.bindery.event.shared.binder.EventHandler;
import com.google.web.bindery.event.shared.binder.GenericEvent;
import com.google.web.bindery.event.shared.binder.impl.GenericEventType;

import elemental2.dom.Console;
import elemental2.dom.DomGlobal;

import nl.aerius.wui.command.PlaceChangeCommand;
import nl.aerius.wui.command.PlaceChangeRequestCommand;
import nl.aerius.wui.command.StatelessCommand;
import nl.aerius.wui.event.CommandEventBus;
import nl.aerius.wui.event.PlaceChangeEvent;

/**
 * Tests that {@link PlaceControllerImpl} ends on the right place, also when the place change has to wait for a running command.
 */
class PlaceControllerImplTest {
  private static final Place START = new NamedPlace("start");
  private static final Place TARGET = new NamedPlace("target");
  private static final Place OTHER = new NamedPlace("other");

  private final CommandEventBus bus = new CommandEventBus();
  private final List<String> log = new ArrayList<>();

  private PlaceControllerImpl controller;

  @BeforeAll
  static void stubGwt() {
    DomGlobal.console = new Console() {
      @Override
      public void log(final Object... args) {
        // Tests ignore log output.
      }
    };
    GWT.setBridge(new ReflectionBinderBridge());
  }

  @AfterAll
  static void resetGwt() {
    DomGlobal.console = null;
    GWT.setBridge(null);
  }

  @BeforeEach
  void startOnStartPlace() {
    controller = new PlaceControllerImpl(bus, place -> place);
    controller.goTo(START);

    on(PlaceChangeCommand.class, c -> log.add("command " + c.getValue()));
    on(PlaceChangeEvent.class, e -> log.add("event " + e.getValue()));
    on(OuterCommand.class, c -> log.add("outer"));
    on(OtherCommand.class, c -> log.add("other command, place " + controller.getPlace()));
  }

  @Test
  void goToWhileNothingRunsStoresPlaceBeforeItReturns() {
    controller.goTo(TARGET);

    assertSame(TARGET, controller.getPlace(), "Place should be the target once goTo returns");
    assertSame(START, controller.getPreviousPlace(), "Previous place should be the start place");
    assertEquals(List.of("command target", "event target"), log, "Place change command and event should run once each");
  }

  @Test
  void placeIsOldDuringCommandAndEvent() {
    final List<Place> seen = new ArrayList<>();
    on(PlaceChangeCommand.class, c -> seen.add(controller.getPlace()));
    on(PlaceChangeEvent.class, e -> seen.add(controller.getPlace()));

    controller.goTo(TARGET);

    assertEquals(List.of(START, START), seen, "Place should still be the old one during the place change command and event");
  }

  @Test
  void goToFromCommandHandlerEndsOnPlace() {
    on(OuterCommand.class, c -> {
      controller.goTo(TARGET);
      log.add("place after goTo " + controller.getPlace());
    });

    bus.fireEvent(new OuterCommand());

    assertSame(TARGET, controller.getPlace(), "Place should be the target after the outer command is done");
    assertSame(START, controller.getPreviousPlace(), "Previous place should be the start place");
    assertEquals(List.of("outer", "place after goTo start", "command target", "event target"), log,
        "Place change should wait until the outer command is done");
  }

  @Test
  void goToFromEventHandlerEndsOnPlace() {
    on(OuterEvent.class, e -> {
      controller.goTo(TARGET);
      log.add("place after goTo " + controller.getPlace());
    });

    bus.fireEvent(new OuterCommand(false));

    assertSame(TARGET, controller.getPlace(), "Place should be the target after the outer command is done");
    assertEquals(List.of("outer", "place after goTo start", "command target", "event target"), log,
        "Place change should wait until the outer event is done");
  }

  @Test
  void commandQueuedByPlaceChangeSeesNewPlace() {
    on(PlaceChangeCommand.class, c -> bus.fireEvent(new OtherCommand()));

    controller.goTo(TARGET);

    assertEquals(List.of("command target", "event target", "other command, place target"), log,
        "A command queued by the place change should see the new place");
  }

  @Test
  void goToFromPlaceChangeEventHandlerEndsOnLastPlace() {
    on(PlaceChangeEvent.class, e -> {
      if (e.getValue() == TARGET) {
        controller.goTo(OTHER);
      }
    });

    controller.goTo(TARGET);

    assertSame(OTHER, controller.getPlace(), "Place should be the place asked for last");
    assertSame(TARGET, controller.getPreviousPlace(), "Previous place should be the first target");
    assertEquals(List.of("command target", "event target", "command other", "event other"), log,
        "Second place change should run after the first one is done");
  }

  @Test
  void cancelledChangeKeepsPlace() {
    cancel(TARGET);

    controller.goTo(TARGET);

    assertSame(START, controller.getPlace(), "Place should not change when the change is cancelled");
    assertEquals(List.of("command target"), log, "A cancelled change should fire no place change event");
  }

  @Test
  void cancelledChangeFromCommandHandlerKeepsPlace() {
    cancel(TARGET);
    on(OuterCommand.class, c -> controller.goTo(TARGET));

    bus.fireEvent(new OuterCommand());

    assertSame(START, controller.getPlace(), "Place should not change when the change is cancelled");
    assertEquals(List.of("outer", "command target"), log, "A cancelled change should fire no place change event");
  }

  @Test
  void redirectedChangeEndsOnRedirect() {
    redirect(TARGET, OTHER);

    controller.goTo(TARGET);

    assertSame(OTHER, controller.getPlace(), "Place should be the redirect");
    assertEquals(List.of("command target", "command other", "event other"), log, "Only the redirect should fire a place change event");
  }

  @Test
  void redirectedChangeFromCommandHandlerEndsOnRedirect() {
    redirect(TARGET, OTHER);
    on(OuterCommand.class, c -> controller.goTo(TARGET));

    bus.fireEvent(new OuterCommand());

    assertSame(OTHER, controller.getPlace(), "Place should be the redirect");
    assertSame(START, controller.getPreviousPlace(), "Previous place should be the place before the redirected change");
    assertEquals(List.of("outer", "command target", "command other", "event other"), log,
        "Only the redirect should fire a place change event");
  }

  @Test
  void redirectedChangeFromEventHandlerEndsOnRedirect() {
    redirect(TARGET, OTHER);
    on(OuterEvent.class, e -> controller.goTo(TARGET));

    bus.fireEvent(new OuterCommand(false));

    assertSame(OTHER, controller.getPlace(), "Place should be the redirect");
    assertEquals(List.of("outer", "command target", "command other", "event other"), log,
        "Only the redirect should fire a place change event");
  }

  @Test
  void commandFiredAfterGoToRunsAfterPlaceIsStored() {
    on(OuterCommand.class, c -> {
      controller.goTo(TARGET);
      bus.fireEvent(new OtherCommand());
    });

    bus.fireEvent(new OuterCommand());

    assertEquals(List.of("outer", "command target", "event target", "other command, place target"), log,
        "A command fired after goTo should run after the place change and see the new place");
  }

  @Test
  void twoQueuedChangesKeepPreviousPlaceRight() {
    on(OuterCommand.class, c -> {
      controller.goTo(TARGET);
      controller.goTo(OTHER);
    });

    bus.fireEvent(new OuterCommand());

    assertSame(OTHER, controller.getPlace(), "Place should be the place asked for last");
    assertSame(TARGET, controller.getPreviousPlace(), "Previous place should be the place asked for first");
  }

  @Test
  void requestWhileNothingRunsStoresPlaceBeforeItReturns() {
    bus.fireEvent(new PlaceChangeRequestCommand(TARGET));

    assertSame(TARGET, controller.getPlace(), "Place should be the target once the request returns");
    assertEquals(List.of("command target", "event target"), log, "Place change command and event should run once each");
  }

  @Test
  void requestFromCommandHandlerWaitsItsTurn() {
    on(OuterCommand.class, c -> {
      bus.fireEvent(new PlaceChangeRequestCommand(TARGET));
      bus.fireEvent(new OtherCommand());
    });

    bus.fireEvent(new OuterCommand());

    assertSame(TARGET, controller.getPlace(), "Place should be the target after the outer command is done");
    assertEquals(List.of("outer", "other command, place start", "command target", "event target"), log,
        "Place change should wait for the commands queued before the request ran");
  }

  @Test
  void firstPlaceHasNoPreviousPlace() {
    final PlaceControllerImpl fresh = new PlaceControllerImpl(new CommandEventBus(), place -> place);

    fresh.goTo(START);

    assertSame(START, fresh.getPlace(), "Place should be the first place");
    assertNull(fresh.getPreviousPlace(), "First place should have no previous place");
  }

  private void cancel(final Place place) {
    on(PlaceChangeCommand.class, c -> {
      if (c.getValue() == place) {
        c.silence();
        c.cancel();
      }
    });
  }

  private void redirect(final Place from, final Place to) {
    on(PlaceChangeCommand.class, c -> {
      if (c.getValue() == from) {
        c.setRedirect(to);
      }
    });
  }

  private <E extends GenericEvent> void on(final Class<E> type, final Consumer<E> handler) {
    bus.addHandler(GenericEventType.getTypeOf(type), e -> handler.accept(type.cast(e)));
  }


  private static class NamedPlace implements Place {
    private final String name;

    NamedPlace(final String name) {
      this.name = name;
    }

    @Override
    public String toString() {
      return name;
    }
  }

  private static class OuterEvent extends GenericEvent {}

  private static class OuterCommand extends StatelessCommand {
    private final boolean silent;

    OuterCommand() {
      this(true);
    }

    OuterCommand(final boolean silent) {
      this.silent = silent;
    }

    @Override
    public boolean isSilent() {
      return silent;
    }

    @Override
    public GenericEvent getEvent() {
      return new OuterEvent();
    }
  }

  private static class OtherCommand extends StatelessCommand {}

  /**
   * Stands in for the event binders that the GWT compiler generates.
   */
  private static class ReflectionBinderBridge extends GWTBridge {
    @Override
    @SuppressWarnings("unchecked")
    public <T> T create(final Class<?> type) {
      if (!EventBinder.class.isAssignableFrom(type)) {
        throw new UnsupportedOperationException(type.getName());
      }

      return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
        bind(args[0], (EventBus) args[1]);
        return null;
      });
    }

    private static void bind(final Object target, final EventBus eventBus) {
      for (final Method method : target.getClass().getMethods()) {
        if (method.isAnnotationPresent(EventHandler.class)) {
          final Class<? extends GenericEvent> type = method.getParameterTypes()[0].asSubclass(GenericEvent.class);
          eventBus.addHandler(GenericEventType.getTypeOf(type), e -> invoke(method, target, e));
        }
      }
    }

    private static void invoke(final Method method, final Object target, final GenericEvent event) {
      try {
        method.invoke(target, event);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }

    @Override
    public String getVersion() {
      return "test";
    }

    @Override
    public boolean isClient() {
      return false;
    }

    @Override
    public void log(final String message, final Throwable e) {
      // Tests ignore log output.
    }
  }
}

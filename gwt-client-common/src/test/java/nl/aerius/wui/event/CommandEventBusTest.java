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
package nl.aerius.wui.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.web.bindery.event.shared.UmbrellaException;
import com.google.web.bindery.event.shared.binder.GenericEvent;
import com.google.web.bindery.event.shared.binder.impl.GenericEventType;

import elemental2.dom.Console;
import elemental2.dom.DomGlobal;

import nl.aerius.wui.command.SimpleGenericCommand;

/**
 * Tests the order in which {@link CommandEventBus} runs commands and events.
 */
class CommandEventBusTest {
  private final CommandEventBus bus = new CommandEventBus();
  private final List<String> log = new ArrayList<>();

  @BeforeAll
  static void stubConsole() {
    DomGlobal.console = new Console() {
      @Override
      public void log(final Object... args) {
        // Tests ignore log output.
      }
    };
  }

  @AfterAll
  static void resetConsole() {
    DomGlobal.console = null;
  }

  @BeforeEach
  void logEverything() {
    on(TestCommand.class, c -> log.add(c.getValue()));
    on(TestEvent.class, e -> log.add(e.getValue() + ".event"));
  }

  @Test
  void commandFiredFromCommandHandlerRunsAfterFirstCommandsEvent() {
    onCommand("A", c -> fire("B"));

    fire("A");

    assertEquals(List.of("A", "A.event", "B", "B.event"), log, "B should run after A and its event");
  }

  @Test
  void commandFiredFromEventHandlerRunsAfterAllHandlersOfThatEvent() {
    onEvent("A", e -> fire("B"));
    onEvent("A", e -> log.add("A.event second handler"));

    fire("A");

    assertEquals(List.of("A", "A.event", "A.event second handler", "B", "B.event"), log, "B should run after every handler of A's event");
  }

  @Test
  void commandFiredFromEventHandlerRunsAfterCommandsQueuedBefore() {
    onCommand("A", c -> fire("B"));
    onEvent("A", e -> fire("C"));
    onEvent("A", e -> log.add("A.event second handler"));

    fire("A");

    assertEquals(List.of("A", "A.event", "A.event second handler", "B", "B.event", "C", "C.event"), log,
        "C should run after B, which was queued before it");
  }

  @Test
  void commandFiredFromPlainEventInsideCommandIsQueued() {
    onCommand("A", c -> bus.fireEvent(new TestEvent("X")));
    onEvent("X", e -> fire("B"));

    fire("A");

    assertEquals(List.of("A", "X.event", "A.event", "B", "B.event"), log, "B should wait until A and its event are done");
  }

  @Test
  void queuedCommandsRunBreadthFirst() {
    onCommand("A", c -> {
      fire("B");
      fire("C");
    });
    onCommand("B", c -> fire("D"));
    onEvent("B", e -> fire("E"));

    fire("A");

    assertEquals(List.of("A", "A.event", "B", "B.event", "C", "C.event", "D", "D.event", "E", "E.event"), log,
        "Queued commands should run in the order they were fired");
  }

  @Test
  void commandFiredWhileNothingRunsExecutesAtOnce() {
    onCommand("A", c -> fire("B"));

    fire("A");
    log.add("returned");
    fire("C");
    log.add("returned");

    assertEquals(List.of("A", "A.event", "B", "B.event", "returned", "C", "C.event", "returned"), log,
        "A command fired while nothing runs should be done before fireEvent returns");
  }

  @Test
  void silencedCommandHasNoEvent() {
    onCommand("A", c -> c.silence());

    fire("A");
    fire("B");

    assertEquals(List.of("A", "B", "B.event"), log, "A silenced command should fire no event");
  }

  @Test
  void plainEventFiresAtOnce() {
    onCommand("A", c -> {
      bus.fireEvent(new TestEvent("X"));
      log.add("A after X");
    });

    bus.fireEvent(new TestEvent("Y"));
    fire("A");

    assertEquals(List.of("Y.event", "A", "X.event", "A after X", "A.event"), log,
        "A plain event should be handled at once, also inside a command");
  }

  @Test
  void failedCommandHasNoEventAndQueueStillRuns() {
    final IllegalStateException failure = new IllegalStateException("A failed");
    onCommand("A", c -> {
      fire("B");
      throw failure;
    });

    final UmbrellaException thrown = assertThrows(UmbrellaException.class, () -> fire("A"), "A failing command should be rethrown");

    assertSame(failure, thrown.getCause(), "The thrown exception should be the handler's");
    assertEquals(List.of("A", "B", "B.event"), log, "A failed command should fire no event, and the queue should still run");
  }

  @Test
  void failureInEventHandlerStillRunsQueue() {
    onCommand("A", c -> fire("B"));
    onEvent("A", e -> {
      throw new IllegalStateException("A.event failed");
    });

    assertThrows(UmbrellaException.class, () -> fire("A"), "A failing event handler should be rethrown");

    assertEquals(List.of("A", "A.event", "B", "B.event"), log, "The queue should still run after an event handler fails");
  }

  @Test
  void firstFailureIsThrownAndLaterOnesAreSuppressed() {
    final IllegalStateException first = new IllegalStateException("A failed");
    final IllegalStateException second = new IllegalStateException("B failed");
    onCommand("A", c -> {
      fire("B");
      fire("C");
      throw first;
    });
    onCommand("B", c -> {
      throw second;
    });

    final UmbrellaException thrown = assertThrows(UmbrellaException.class, () -> fire("A"), "A failing command should be rethrown");

    assertSame(first, thrown.getCause(), "The first failure should be thrown");
    assertEquals(1, thrown.getSuppressed().length, "The second failure should be suppressed");
    assertSame(second, thrown.getSuppressed()[0].getCause(), "The suppressed failure should be the one of B");
    assertEquals(List.of("A", "B", "C", "C.event"), log, "C should still run after A and B fail");
  }

  @Test
  void busWorksAfterFailure() {
    onCommand("A", c -> {
      throw new IllegalStateException("A failed");
    });
    onCommand("B", c -> fire("C"));

    assertThrows(UmbrellaException.class, () -> fire("A"), "A failing command should be rethrown");
    log.clear();
    fire("B");
    log.add("returned");

    assertEquals(List.of("B", "B.event", "C", "C.event", "returned"), log, "The bus should run commands again after a failure");
  }

  @Test
  void sourceReachesCommandAndEvent() {
    final Object source = new Object();
    final List<Object> sources = new ArrayList<>();
    onCommand("A", c -> {
      sources.add(c.getSource());
      bus.fireEventFromSource(new TestCommand("B"), source);
    });
    onEvent("A", e -> sources.add(e.getSource()));
    onCommand("B", c -> sources.add(c.getSource()));
    onEvent("B", e -> sources.add(e.getSource()));

    bus.fireEventFromSource(new TestCommand("A"), source);

    assertEquals(List.of(source, source, source, source), sources, "Every command and event should get the source");
  }

  @Test
  void commandWithoutSourceHasNoSource() {
    final List<Object> sources = new ArrayList<>();
    onCommand("A", c -> sources.add(String.valueOf(c.getSource())));
    onEvent("A", e -> sources.add(String.valueOf(e.getSource())));

    fire("A");

    assertEquals(List.of("null", "null"), sources, "A command fired without a source, and its event, should have no source");
  }

  private void fire(final String name) {
    bus.fireEvent(new TestCommand(name));
  }

  private void onCommand(final String name, final Consumer<TestCommand> handler) {
    on(TestCommand.class, e -> {
      if (name.equals(e.getValue())) {
        handler.accept(e);
      }
    });
  }

  private void onEvent(final String name, final Consumer<TestEvent> handler) {
    on(TestEvent.class, e -> {
      if (name.equals(e.getValue())) {
        handler.accept(e);
      }
    });
  }

  private <E extends GenericEvent> void on(final Class<E> type, final Consumer<E> handler) {
    bus.addHandler(GenericEventType.getTypeOf(type), e -> handler.accept(type.cast(e)));
  }


  private static class TestCommand extends SimpleGenericCommand<String, TestEvent> {
    TestCommand(final String name) {
      super(name);
    }

    @Override
    protected TestEvent createEvent(final String name) {
      return new TestEvent(name);
    }
  }

  private static class TestEvent extends SimpleGenericEvent<String> {
    TestEvent(final String name) {
      super(name);
    }
  }
}

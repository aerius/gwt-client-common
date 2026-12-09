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

import java.util.ArrayDeque;
import java.util.Deque;

import com.google.web.bindery.event.shared.Event;
import com.google.web.bindery.event.shared.SimpleEventBus;

import nl.aerius.wui.command.Command;
import nl.aerius.wui.dev.GWTProd;

/**
 * Event bus that runs commands one at a time, in the order they were fired.
 *
 * A command fired while another command runs waits until that command, its event and all handlers of that event are done.
 * Plain events fire at once.
 */
public class CommandEventBus extends SimpleEventBus {
  private final Deque<Runnable> queue = new ArrayDeque<>();

  private boolean commandInProgress;

  @Override
  public void fireEvent(final Event<?> event) {
    doInnerFire(event, null);
  }

  @Override
  public void fireEventFromSource(final Event<?> event, final Object source) {
    doInnerFire(event, source);
  }

  private void doInnerFire(final Event<?> event, final Object source) {
    if (!(event instanceof Command)) {
      // 1. Dispatch a plain event at once.
      dispatch(event, source);
    } else if (commandInProgress) {
      // 2. Queue a command fired while another command runs.
      GWTProd.log("Deferring command. ", event);
      queue.add(() -> run(event, source));
    } else {
      // 3. Run the command, then every command queued in the meantime.
      runWithQueue(() -> run(event, source));
    }
  }

  /**
   * Runs the command and then everything that got queued, and throws the first failure after the queue is empty.
   */
  private void runWithQueue(final Runnable first) {
    RuntimeException failure = null;
    commandInProgress = true;
    try {
      for (Runnable next = first; next != null; next = queue.poll()) {
        try {
          next.run();
        } catch (final RuntimeException e) {
          if (failure == null) {
            failure = e;
          } else {
            failure.addSuppressed(e);
          }
        }
      }
    } finally {
      queue.clear();
      commandInProgress = false;
    }

    if (failure != null) {
      throw failure;
    }
  }

  private void run(final Event<?> event, final Object source) {
    dispatch(event, source);

    final Command<?> command = (Command<?>) event;
    // Silence state could have been changed in-flight
    if (!command.isSilent()) {
      doInnerFire(command.getEvent(), source);
    }
  }

  private void dispatch(final Event<?> event, final Object source) {
    if (source == null) {
      tryInnerFire(event);
    } else {
      tryInnerFireFromSource(event, source);
    }
  }

  protected void tryInnerFire(final Event<?> event) {
    super.fireEvent(event);
  }

  protected void tryInnerFireFromSource(final Event<?> event, final Object source) {
    super.fireEventFromSource(event, source);
  }
}

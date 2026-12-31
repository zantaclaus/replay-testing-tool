package replay.adapter;

import java.util.List;
import java.util.Set;

/**
 * Connects one handler to the Replay Tool.
 *
 * <p>Write one public class with a public no-argument constructor per handler, next to the handler,
 * and list it in {@code META-INF/services/replay.adapter.ReplayAdapter}. A Scala {@code object} has
 * no such constructor and cannot be an adapter.
 *
 * <h2>What the tool does with it</h2>
 *
 * <p>For every recorded run of the handler the tool calls {@link #input(String)} with the recorded
 * input, then {@link #replay(Object, RecordedCalls)} with the decoded input and that run's recorded
 * calls, and compares the returned output with the output production recorded.
 *
 * <h2>Sharing between runs</h2>
 *
 * <p>Runs are replayed in parallel lanes. The tool creates one adapter instance per lane, and a new
 * one after a run timed out. An instance replays one run at a time, so instance fields need no
 * synchronisation. Anything static (a Scala {@code object}, a companion, a cache) is shared by all
 * lanes and must be immutable or thread-safe. {@code replay} must be a function of its arguments:
 * no state may carry from one run to the next, or the same hour would give different verdicts with
 * a different number of lanes.
 *
 * <p>A run may be replayed more than once. The first run of a lane always is: it is replayed once
 * with its result dropped, to load the classes, and then again to be counted. State that is kept
 * from one run to the next therefore already shows in the first run counted.
 *
 * <p>{@link #handler()}, {@link #states()}, {@link #taskTypes()}, {@link #coverage()} and
 * {@link #rules()} are read once, when the image is built and again before a replay starts, from an
 * instance that never replays a run. They must return constants.
 *
 * <h2>What leaves the replay</h2>
 *
 * <p>Nothing an adapter returns or throws while replaying reaches a log, the database or the report,
 * except the paths at which the output differs, the names passed to
 * {@link RecordedCalls#answer(String, String, String)} and the class name of a thrown exception.
 * Exception messages, causes and stack traces are never read, and whatever the handler prints is
 * discarded.
 *
 * @param <I> the handler's own input type
 */
public interface ReplayAdapter<I> {

  /**
   * The handler's name as the pages show it, for example {@code "allocate-order"}: a letter or
   * underscore, then up to 63 letters, digits, underscores or hyphens. The image build refuses any
   * other name.
   *
   * @return a name that is unique within an image
   */
  String handler();

  /**
   * The recorded final states this handler knows. A run recorded in any other state is
   * {@code out of scope}: it is counted, never replayed, and is not a mismatch.
   *
   * @return the states, as production recorded them
   */
  Set<String> states();

  /**
   * Decodes the recorded input with the handler's own codec.
   *
   * @param recordedInput the run's input as production recorded it, a JSON document
   * @return the input the handler takes
   * @throws Exception anything thrown here makes the run {@code bad input}, a replay error
   */
  I input(String recordedInput) throws Exception;

  /**
   * Runs the handler on one input and returns what it produced.
   *
   * <p>Build the handler with service clients that take their answers from {@code calls}, so the
   * handler itself does not know it is being replayed. All of the run's work must be finished when
   * this returns: block on anything asynchronous.
   *
   * @param input the value {@link #input(String)} returned for this run
   * @param calls the calls production made in this run; valid for this run only
   * @return the handler's output as a JSON document, in the shape production recorded it. Text that
   *     is not JSON makes the run {@code unit failed}
   * @throws Exception anything thrown here makes the run a {@code new-path error}, named by the
   *     exception's class. Do not catch what {@link RecordedCalls#answer(String, String, String)}
   *     throws
   */
  String replay(I input, RecordedCalls calls) throws Exception;

  /**
   * The recorded task types that belong to this handler. A run of any other type is
   * {@code out of scope}.
   *
   * @return the task types; by default the one named like the handler
   */
  default Set<String> taskTypes() {
    return Set.of(handler());
  }

  /**
   * The code under test, which coverage is measured for.
   *
   * <p>Whatever is returned, the tool leaves out the adapter class with everything nested in it, the
   * image's test jars, classes named {@code *Spec} or {@code *Test}, and the classes a macro wrote
   * where circe derives a codec.
   *
   * @return the scope; by default the adapter's own package and its sub-packages
   */
  default CoverageScope coverage() {
    return CoverageScope.packageOf(getClass());
  }

  /**
   * The known differences between the new code and production.
   *
   * @return the rules; a new handler starts with none
   */
  default List<Rule> rules() {
    return List.of();
  }
}

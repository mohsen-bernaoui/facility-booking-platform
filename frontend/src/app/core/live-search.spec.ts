import { Observable, of, Subject, throwError } from 'rxjs';
import { liveSearch, SearchState } from './live-search';

describe('liveSearch', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function start(load: (q: string) => Observable<string>, visible = () => true) {
    const typed = new Subject<string>();
    const refresh = new Subject<void>();
    const seen: SearchState<string, string>[] = [];
    const subscription = liveSearch(typed, '', load, refresh, visible).subscribe((s) =>
      seen.push(s),
    );
    return { typed, refresh, subscription, latest: () => seen.at(-1)! };
  }

  it('waits for typing to pause and skips a query it already has', () => {
    const load = vi.fn((q: string) => of(`rooms for ${q}`));
    const { typed, latest } = start(load);

    typed.next('a');
    vi.advanceTimersByTime(299);
    typed.next('at');
    vi.advanceTimersByTime(300);

    expect(load.mock.calls.map(([q]) => q)).toEqual(['', 'at']);
    expect(latest().result).toEqual({ query: 'at', data: 'rooms for at' });
    typed.next('at');
    vi.advanceTimersByTime(300);
    expect(load).toHaveBeenCalledTimes(2);
  });

  it('cancels an older request when a newer query starts', () => {
    const answers: Record<string, Subject<string>> = { '': new Subject(), b: new Subject() };
    const { typed, latest } = start((q) => answers[q]);

    typed.next('b');
    vi.advanceTimersByTime(300);
    answers['b'].next('new');
    answers[''].next('old, arriving late');

    expect(latest().result?.data).toBe('new');
  });

  it('refreshes every 30 seconds while visible, and on request', () => {
    let visible = true;
    const load = vi.fn(() => of('rooms'));
    const { refresh } = start(load, () => visible);

    vi.advanceTimersByTime(30_000);
    refresh.next();
    expect(load).toHaveBeenCalledTimes(3);
    visible = false;
    vi.advanceTimersByTime(90_000);
    expect(load).toHaveBeenCalledTimes(3);
  });

  it('shows a refresh that was asked for as loading, and keeps a timed one quiet', () => {
    const answer = new Subject<string>();
    const { refresh, latest } = start(() => answer);

    answer.next('rooms');
    vi.advanceTimersByTime(30_000);
    expect(latest().loading).toBe(false);
    refresh.next();
    expect(latest()).toMatchObject({ loading: true, result: { data: 'rooms' } });
    answer.next('rooms again');
    expect(latest().loading).toBe(false);
  });

  it('keeps the last answer when a request fails, and recovers', () => {
    let fail = false;
    const { refresh, latest } = start(() =>
      fail ? throwError(() => new Error('down')) : of('rooms'),
    );

    fail = true;
    refresh.next();
    expect(latest().result?.data).toBe('rooms');
    expect(latest().error).toBeDefined();
    fail = false;
    refresh.next();
    expect(latest().error).toBeUndefined();
  });
});

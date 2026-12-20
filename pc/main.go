// Nudge for Claude Code: Claude Code 훅으로 작업 시간과 "끝난 뒤 돌아오기까지 걸린 시간"을 기록하고,
// 작업이 끝나면 ntfy 중계 서버를 거쳐 안드로이드 앱에 알린다.
//
// 사용법
//   nudge              설치(자기 복사, 훅 등록, 연결 코드 발급, 폰 연결 대기)
//   nudge code         연결 코드 다시 보기
//   nudge pair         폰 연결을 다시 기다리기
//   nudge test         폰으로 테스트 알림 보내기
//   nudge stats [일수] 최근 통계 (기본 7일)
//   nudge min <초>     이보다 짧은 작업은 폰에 보내지 않음 (기본 10초)
//   nudge status       설치 상태 보기
//   nudge uninstall    훅 제거 (기록은 남김)
//   nudge hook <이벤트> Claude Code가 부르는 내부 명령
package main

import (
	"bufio"
	"bytes"
	"crypto/rand"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math/big"
	"net/http"
	"os"
	"path/filepath"
	"runtime"
	"sort"
	"strconv"
	"strings"
	"time"
)

const (
	defaultRelay   = "https://ntfy.sh"
	topicPrefix    = "cfocus-" // 폰 앱과 맞춰야 해서 예전 이름(claude-focus) 그대로 둔다
	codeAlphabet   = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
	backupSuffix   = ".bak-nudge"
	legacyName     = "claude-focus" // 이름을 바꾸기 전 버전. 설치할 때 옮겨 온다
	pairWait       = 10 * time.Minute
	maxReturnGap   = 3 * time.Hour // 이보다 오래 비우면 "자리를 떠난 것"으로 보고 복귀 시간에서 뺀다
	defaultMinSecs = 10            // 폰 앱이 자기 기준(기본 30초)으로 한 번 더 거른다
)

// ---------- 경로와 설정 ----------

type Config struct {
	Code       string `json:"code"`
	Paired     bool   `json:"paired"`
	Device     string `json:"device,omitempty"`
	MinSeconds int    `json:"min_seconds"`
}

func homeDir() string {
	h, err := os.UserHomeDir()
	if err != nil {
		fatal("홈 폴더를 찾지 못했어요: %v", err)
	}
	return h
}

func dataDir() string      { return filepath.Join(homeDir(), ".nudge") }
func configPath() string   { return filepath.Join(dataDir(), "config.json") }
func eventsPath() string   { return filepath.Join(dataDir(), "events.jsonl") }
func statePath() string    { return filepath.Join(dataDir(), "state.json") }
func settingsPath() string { return filepath.Join(homeDir(), ".claude", "settings.json") }

func binPath() string {
	name := "nudge"
	if runtime.GOOS == "windows" {
		name += ".exe"
	}
	return filepath.Join(dataDir(), "bin", name)
}

func relay() string {
	for _, k := range []string{"NUDGE_RELAY", "CF_RELAY"} {
		if r := strings.TrimSpace(os.Getenv(k)); r != "" {
			return strings.TrimRight(r, "/")
		}
	}
	return defaultRelay
}

func legacyDir() string { return filepath.Join(homeDir(), "."+legacyName) }

// 예전 이름(~/.claude-focus)으로 설치돼 있으면 설정·기록을 ~/.nudge 로 옮긴다.
// 연결 코드가 그대로라서 폰을 다시 연결할 필요가 없다. 예전 훅은 patchSettings가 지운다.
func migrateLegacy() (bool, error) {
	old := legacyDir()
	if _, err := os.Stat(old); err != nil {
		return false, nil
	}
	if _, err := os.Stat(configPath()); err == nil {
		return false, nil // 이미 새 설치가 있으면 건드리지 않는다
	}
	if err := os.MkdirAll(dataDir(), 0o755); err != nil {
		return false, err
	}
	for _, name := range []string{"config.json", "events.jsonl", "state.json"} {
		b, err := os.ReadFile(filepath.Join(old, name))
		if errors.Is(err, os.ErrNotExist) {
			continue
		} else if err != nil {
			return false, err
		}
		if err := os.WriteFile(filepath.Join(dataDir(), name), b, 0o644); err != nil {
			return false, err
		}
	}
	// 예전 폴더는 지우지 않고 이름만 바꿔 둔다 (만일을 위한 백업).
	os.Rename(old, old+"-old")
	return true, nil
}

// 우리 훅인지: 새 이름의 실행 파일 경로나 예전 이름이 들어 있으면 우리 것.
func isOurHook(v any) bool {
	b, _ := json.Marshal(v)
	s := strings.ReplaceAll(string(b), `\\`, "/")
	return strings.Contains(s, "/.nudge/bin/nudge") || strings.Contains(s, legacyName)
}

func loadConfig() (*Config, error) {
	b, err := os.ReadFile(configPath())
	if err != nil {
		return nil, err
	}
	var c Config
	if err := json.Unmarshal(b, &c); err != nil {
		return nil, err
	}
	if c.MinSeconds < 0 {
		c.MinSeconds = 0
	}
	return &c, nil
}

func saveConfig(c *Config) error {
	b, _ := json.MarshalIndent(c, "", "  ")
	return writeAtomic(configPath(), b)
}

func writeAtomic(path string, b []byte) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	tmp := fmt.Sprintf("%s.tmp%d", path, os.Getpid())
	if err := os.WriteFile(tmp, b, 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

func newCode() string {
	var sb strings.Builder
	for i := 0; i < 12; i++ {
		if i > 0 && i%4 == 0 {
			sb.WriteByte('-')
		}
		n, err := rand.Int(rand.Reader, big.NewInt(int64(len(codeAlphabet))))
		if err != nil {
			fatal("난수를 만들지 못했어요: %v", err)
		}
		sb.WriteByte(codeAlphabet[n.Int64()])
	}
	return sb.String()
}

// 폰 앱과 같은 규칙: 영문·숫자만 남기고 소문자로.
func topicFor(code string) string {
	var sb strings.Builder
	for _, r := range strings.ToLower(code) {
		if (r >= 'a' && r <= 'z') || (r >= '0' && r <= '9') {
			sb.WriteRune(r)
		}
	}
	return topicPrefix + sb.String()
}

// ---------- 중계 서버 ----------

var httpClient = &http.Client{Timeout: 6 * time.Second}

type Msg struct {
	Type  string `json:"type"`
	Title string `json:"title,omitempty"`
	Body  string `json:"body,omitempty"`
	Dur   int64  `json:"dur,omitempty"`
	TS    int64  `json:"ts"`
	From  string `json:"from,omitempty"`
}

func publish(code string, m Msg) error {
	m.TS = time.Now().Unix()
	m.From = "pc"
	b, _ := json.Marshal(m)
	req, err := http.NewRequest("POST", relay()+"/"+topicFor(code), bytes.NewReader(b))
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "nudge")
	resp, err := httpClient.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	io.Copy(io.Discard, resp.Body)
	if resp.StatusCode/100 != 2 {
		return fmt.Errorf("중계 서버 응답 %d", resp.StatusCode)
	}
	return nil
}

type relayLine struct {
	ID      string `json:"id"`
	Time    int64  `json:"time"`
	Event   string `json:"event"`
	Message string `json:"message"`
}

// since 이후 토픽에 올라온 메시지를 한 번 가져온다.
func poll(code, since string) ([]relayLine, error) {
	req, err := http.NewRequest("GET", relay()+"/"+topicFor(code)+"/json?poll=1&since="+since, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "nudge")
	resp, err := httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode/100 != 2 {
		return nil, fmt.Errorf("중계 서버 응답 %d", resp.StatusCode)
	}
	var out []relayLine
	sc := bufio.NewScanner(resp.Body)
	sc.Buffer(make([]byte, 64*1024), 1024*1024)
	for sc.Scan() {
		var l relayLine
		if json.Unmarshal(sc.Bytes(), &l) == nil && l.Event == "message" {
			out = append(out, l)
		}
	}
	return out, sc.Err()
}

// ---------- 설치 ----------

func install() {
	fmt.Println("Nudge for Claude Code 설치를 시작해요.")
	fmt.Println()

	moved, err := migrateLegacy()
	if err != nil {
		fatal("예전 설치(~/.%s)를 옮기지 못했어요: %v", legacyName, err)
	}
	if moved {
		fmt.Printf("  예전 설치(~/.%s)의 설정과 기록을 옮겼어요. 폰은 다시 연결하지 않아도 돼요.\n", legacyName)
	}

	// 1. 자기 자신을 ~/.nudge/bin 으로 복사
	if err := copySelf(); err != nil {
		fatal("실행 파일을 복사하지 못했어요: %v", err)
	}
	fmt.Println("  [1/3] 실행 파일 복사:", binPath())

	// 2. 설정 (기존 코드가 있으면 그대로 써서 폰 연결을 유지)
	cfg, err := loadConfig()
	if err != nil {
		cfg = &Config{Code: newCode(), MinSeconds: defaultMinSecs}
		if err := saveConfig(cfg); err != nil {
			fatal("설정을 저장하지 못했어요: %v", err)
		}
	}

	// 3. 훅 등록
	if err := patchSettings(true); err != nil {
		fatal("Claude Code 설정에 훅을 넣지 못했어요: %v", err)
	}
	fmt.Println("  [2/3] 훅 등록:", settingsPath())
	fmt.Println("  [3/3] 연결 코드 준비 완료")
	fmt.Println()
	fmt.Println("설치가 끝났어요. 훅은 새로 연 Claude Code 세션부터 적용돼요.")
	fmt.Println()

	if cfg.Paired {
		fmt.Printf("이미 폰(%s)과 연결돼 있어요. 연결 코드: %s\n", orDash(cfg.Device), cfg.Code)
		fmt.Println("다시 연결하려면 `nudge pair`, 알림 확인은 `nudge test`.")
		return
	}
	waitPair(cfg)
}

func copySelf() error {
	src, err := os.Executable()
	if err != nil {
		return err
	}
	if s, err := filepath.EvalSymlinks(src); err == nil {
		src = s
	}
	dst := binPath()
	if sameFile(src, dst) {
		return nil
	}
	if err := os.MkdirAll(filepath.Dir(dst), 0o755); err != nil {
		return err
	}
	data, err := os.ReadFile(src)
	if err != nil {
		return err
	}
	// 실행 중인 exe는 덮어쓸 수 없지만 이름은 바꿀 수 있어서, 기존 파일을 .old로 밀어낸다.
	if _, err := os.Stat(dst); err == nil {
		old := dst + ".old"
		os.Remove(old)
		if err := os.Rename(dst, old); err != nil {
			return err
		}
	}
	return os.WriteFile(dst, data, 0o755)
}

func sameFile(a, b string) bool {
	sa, err1 := os.Stat(a)
	sb, err2 := os.Stat(b)
	return err1 == nil && err2 == nil && os.SameFile(sa, sb)
}

func hookCommand(event string) string {
	p := filepath.ToSlash(binPath())
	return fmt.Sprintf("\"%s\" hook %s", p, event)
}

// add=true면 훅을 (다시) 넣고, false면 nudge 훅만 뺀다. 다른 설정은 건드리지 않는다.
func patchSettings(add bool) error {
	path := settingsPath()
	settings := map[string]any{}
	raw, err := os.ReadFile(path)
	if err == nil {
		if len(bytes.TrimSpace(raw)) > 0 {
			if err := json.Unmarshal(raw, &settings); err != nil {
				return fmt.Errorf("%s 를 읽지 못했어요(JSON 오류): %v", path, err)
			}
		}
		_, errOld := os.Stat(path + ".bak-" + legacyName)
		if _, err := os.Stat(path + backupSuffix); errors.Is(err, os.ErrNotExist) && errOld != nil {
			if err := os.WriteFile(path+backupSuffix, raw, 0o644); err != nil {
				return err
			}
		}
	} else if !errors.Is(err, os.ErrNotExist) {
		return err
	}

	hooks, _ := settings["hooks"].(map[string]any)
	if hooks == nil {
		hooks = map[string]any{}
	}
	events := map[string]string{"UserPromptSubmit": "prompt", "Stop": "stop", "Notification": "notify"}
	for ev, arg := range events {
		list, _ := hooks[ev].([]any)
		var kept []any
		for _, item := range list {
			if !isOurHook(item) {
				kept = append(kept, item)
			}
		}
		if add {
			kept = append(kept, map[string]any{
				"hooks": []any{map[string]any{
					"type":    "command",
					"command": hookCommand(arg),
					"timeout": 10,
				}},
			})
		}
		if len(kept) == 0 {
			delete(hooks, ev)
		} else {
			hooks[ev] = kept
		}
	}
	if len(hooks) == 0 {
		delete(settings, "hooks")
	} else {
		settings["hooks"] = hooks
	}

	var buf bytes.Buffer
	enc := json.NewEncoder(&buf)
	enc.SetEscapeHTML(false)
	enc.SetIndent("", "  ")
	if err := enc.Encode(settings); err != nil {
		return err
	}
	return writeAtomic(path, buf.Bytes())
}

func waitPair(cfg *Config) {
	fmt.Println("────────────────────────────────")
	fmt.Println("  폰 앱에 이 연결 코드를 입력하세요")
	fmt.Println()
	fmt.Println("        " + cfg.Code)
	fmt.Println("────────────────────────────────")
	fmt.Printf("폰 연결을 최대 %d분 기다려요. 창을 닫아도 설치는 이미 끝났어요.\n", int(pairWait.Minutes()))

	// 폰에서 먼저 "연결하기"를 누른 경우도 받도록 15분 전 신호까지 본다.
	since := strconv.FormatInt(time.Now().Add(-15*time.Minute).Unix(), 10)
	deadline := time.Now().Add(pairWait)
	failures := 0
	for time.Now().Before(deadline) {
		msgs, err := poll(cfg.Code, since)
		if err != nil {
			failures++
			if failures == 3 {
				fmt.Println("  (중계 서버에 연결이 잘 안 돼요. 인터넷을 확인해 주세요. 계속 기다려요.)")
			}
		} else {
			failures = 0
		}
		for _, l := range msgs {
			since = l.ID
			var m struct {
				Type   string `json:"type"`
				Device string `json:"device"`
			}
			if json.Unmarshal([]byte(l.Message), &m) == nil && m.Type == "pair" {
				cfg.Paired = true
				cfg.Device = m.Device
				if err := saveConfig(cfg); err != nil {
					fatal("설정을 저장하지 못했어요: %v", err)
				}
				fmt.Println()
				fmt.Printf("폰(%s)과 연결됐어요!\n", orDash(m.Device))
				publish(cfg.Code, Msg{Type: "paired", Title: "PC와 연결됐어요", Body: "Claude 작업이 끝나면 여기로 알려 드릴게요."})
				return
			}
		}
		time.Sleep(3 * time.Second)
	}
	fmt.Println()
	fmt.Println("시간 안에 폰 연결이 확인되지 않았어요. 나중에 `nudge pair`로 다시 기다릴 수 있어요.")
	fmt.Println("(폰에서 코드를 이미 넣었다면 `nudge test`로 알림이 오는지 확인해 보세요.)")
}

// ---------- 훅 ----------

type hookInput struct {
	SessionID        string `json:"session_id"`
	Cwd              string `json:"cwd"`
	Message          string `json:"message"`
	NotificationType string `json:"notification_type"`
}

type event struct {
	T        int64  `json:"t"` // 유닉스 밀리초
	E        string `json:"e"` // prompt | stop | notify
	S        string `json:"s"`
	Cwd      string `json:"cwd,omitempty"`
	Dur      int64  `json:"dur,omitempty"` // stop: 작업 시간(초)
	Notified bool   `json:"n,omitempty"`
}

type sessionState struct {
	Start    int64 `json:"start"`     // 작업 시작(밀리초), 0이면 작업 중 아님
	LastSeen int64 `json:"last_seen"` // 마지막 이벤트(밀리초)
}

func runHook(kind string) {
	// 훅은 어떤 경우에도 Claude Code를 방해하면 안 된다: 오류는 삼키고 항상 0으로 끝낸다.
	defer func() { recover(); os.Exit(0) }()

	var in hookInput
	raw, _ := io.ReadAll(io.LimitReader(os.Stdin, 4<<20))
	json.Unmarshal(raw, &in)
	if in.SessionID == "" {
		in.SessionID = "unknown"
	}

	now := time.Now()
	nowMs := now.UnixMilli()
	cfg, _ := loadConfig()
	state := loadState()
	st := state[in.SessionID]

	ev := event{T: nowMs, S: in.SessionID, Cwd: in.Cwd}
	switch kind {
	case "prompt":
		ev.E = "prompt"
		if st.Start == 0 { // 작업 중에 덧붙인 입력은 새 작업으로 치지 않는다
			st.Start = nowMs
		}
	case "stop":
		ev.E = "stop"
		if st.Start > 0 {
			ev.Dur = (nowMs - st.Start) / 1000
		}
		st.Start = 0
		if cfg != nil && cfg.Paired && ev.Dur >= int64(cfg.MinSeconds) {
			body := fmt.Sprintf("%s 동안 일했어요", humanDur(time.Duration(ev.Dur)*time.Second))
			if base := filepath.Base(in.Cwd); in.Cwd != "" && base != "." {
				body += " · " + base
			}
			err := publish(cfg.Code, Msg{Type: "done", Title: "Claude 작업이 끝났어요", Body: body, Dur: ev.Dur})
			ev.Notified = err == nil
		}
	case "notify":
		ev.E = "notify"
		idle := in.NotificationType == "idle_prompt" || strings.Contains(strings.ToLower(in.Message), "waiting for your input")
		running := int64(0)
		if st.Start > 0 {
			running = (nowMs - st.Start) / 1000
		}
		// 끝났다는 알림은 Stop에서 이미 보냈으니, 작업 도중 확인을 기다릴 때만 알린다.
		if !idle && cfg != nil && cfg.Paired && running >= int64(cfg.MinSeconds) {
			msg := in.Message
			if msg == "" {
				msg = "Claude가 확인을 기다리고 있어요"
			}
			err := publish(cfg.Code, Msg{Type: "attention", Title: "Claude가 기다리고 있어요", Body: msg, Dur: running})
			ev.Notified = err == nil
		}
	default:
		return
	}
	st.LastSeen = nowMs
	state[in.SessionID] = st
	saveState(state, nowMs)
	appendEvent(ev)
}

func loadState() map[string]sessionState {
	m := map[string]sessionState{}
	if b, err := os.ReadFile(statePath()); err == nil {
		json.Unmarshal(b, &m)
	}
	return m
}

func saveState(m map[string]sessionState, nowMs int64) {
	cutoff := nowMs - (48 * time.Hour).Milliseconds()
	for k, v := range m {
		if v.LastSeen < cutoff {
			delete(m, k)
		}
	}
	b, _ := json.Marshal(m)
	writeAtomic(statePath(), b)
}

func appendEvent(ev event) {
	os.MkdirAll(dataDir(), 0o755)
	f, err := os.OpenFile(eventsPath(), os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0o644)
	if err != nil {
		return
	}
	defer f.Close()
	b, _ := json.Marshal(ev)
	f.Write(append(b, '\n'))
}

// ---------- 통계 ----------

type task struct {
	start, end time.Time
	notified   bool
	returnGap  time.Duration // 끝난 뒤 다음 입력까지, 없으면 -1
}

func stats(days int) {
	f, err := os.Open(eventsPath())
	if err != nil {
		fmt.Println("아직 기록이 없어요. 새 Claude Code 세션에서 작업을 한 번 시켜 보세요.")
		return
	}
	defer f.Close()

	bySession := map[string][]event{}
	sc := bufio.NewScanner(f)
	sc.Buffer(make([]byte, 64*1024), 1024*1024)
	for sc.Scan() {
		var e event
		if json.Unmarshal(sc.Bytes(), &e) == nil && e.E != "" {
			bySession[e.S] = append(bySession[e.S], e)
		}
	}

	var tasks []task
	for _, evs := range bySession {
		sort.Slice(evs, func(i, j int) bool { return evs[i].T < evs[j].T })
		var start int64
		for i, e := range evs {
			switch e.E {
			case "prompt":
				if start == 0 {
					start = e.T
				}
			case "stop":
				if start == 0 {
					continue
				}
				t := task{start: time.UnixMilli(start), end: time.UnixMilli(e.T), notified: e.Notified, returnGap: -1}
				for _, n := range evs[i+1:] {
					if n.E == "prompt" {
						if g := time.Duration(n.T-e.T) * time.Millisecond; g <= maxReturnGap {
							t.returnGap = g
						}
						break
					}
				}
				tasks = append(tasks, t)
				start = 0
			}
		}
	}

	now := time.Now()
	today := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, now.Location())
	from := today.AddDate(0, 0, -(days - 1))
	var in []task
	for _, t := range tasks {
		if !t.end.Before(from) {
			in = append(in, t)
		}
	}
	fmt.Printf("최근 %d일 (%s ~ %s)\n\n", days, from.Format("01/02"), today.Format("01/02"))
	if len(in) == 0 {
		fmt.Println("이 기간에는 끝난 작업이 없어요.")
		return
	}

	var work []time.Duration
	var gapsAll, gapsNotified []time.Duration
	for _, t := range in {
		work = append(work, t.end.Sub(t.start))
		if t.returnGap >= 0 {
			gapsAll = append(gapsAll, t.returnGap)
			if t.notified {
				gapsNotified = append(gapsNotified, t.returnGap)
			}
		}
	}
	fmt.Println("Claude 작업")
	fmt.Printf("  횟수 %d회 · 합계 %s · 평균 %s · 가장 긴 작업 %s\n\n",
		len(work), humanDur(sum(work)), humanDur(avg(work)), humanDur(maxOf(work)))

	printGaps := func(label string, g []time.Duration) {
		if len(g) == 0 {
			fmt.Printf("%s\n  기록 없음\n\n", label)
			return
		}
		fmt.Printf("%s · %d회\n  평균 %s · 중간값 %s · 가장 늦게 %s · 합계 %s\n\n",
			label, len(g), humanDur(avg(g)), humanDur(median(g)), humanDur(maxOf(g)), humanDur(sum(g)))
	}
	printGaps("끝난 뒤 돌아오기까지 (전체)", gapsAll)
	printGaps("끝난 뒤 돌아오기까지 (폰으로 알림을 보낸 작업)", gapsNotified)

	fmt.Println("날짜별")
	fmt.Println("  날짜    작업   작업 시간    평균 복귀")
	for d := from; !d.After(today); d = d.AddDate(0, 0, 1) {
		next := d.AddDate(0, 0, 1)
		var w, g []time.Duration
		for _, t := range in {
			if !t.end.Before(d) && t.end.Before(next) {
				w = append(w, t.end.Sub(t.start))
				if t.returnGap >= 0 {
					g = append(g, t.returnGap)
				}
			}
		}
		ret := "-"
		if len(g) > 0 {
			ret = humanDur(avg(g))
		}
		fmt.Printf("  %s %4d회  %-11s  %s\n", d.Format("01/02"), len(w), humanDur(sum(w)), ret)
	}
	fmt.Printf("\n(%s 넘게 비운 경우는 자리를 떠난 것으로 보고 복귀 시간에서 뺐어요.)\n", humanDur(maxReturnGap))
}

func sum(d []time.Duration) (s time.Duration) {
	for _, x := range d {
		s += x
	}
	return
}
func avg(d []time.Duration) time.Duration { return sum(d) / time.Duration(len(d)) }
func maxOf(d []time.Duration) (m time.Duration) {
	for _, x := range d {
		if x > m {
			m = x
		}
	}
	return
}
func median(d []time.Duration) time.Duration {
	s := append([]time.Duration(nil), d...)
	sort.Slice(s, func(i, j int) bool { return s[i] < s[j] })
	if len(s)%2 == 1 {
		return s[len(s)/2]
	}
	return (s[len(s)/2-1] + s[len(s)/2]) / 2
}

func humanDur(d time.Duration) string {
	s := int64(d.Round(time.Second) / time.Second)
	h, m, sec := s/3600, (s%3600)/60, s%60
	switch {
	case h > 0:
		return fmt.Sprintf("%d시간 %d분", h, m)
	case m > 0:
		return fmt.Sprintf("%d분 %d초", m, sec)
	default:
		return fmt.Sprintf("%d초", sec)
	}
}

// ---------- 기타 명령 ----------

func mustConfig() *Config {
	cfg, err := loadConfig()
	if err != nil {
		fatal("아직 설치되지 않았어요. 실행 파일을 인자 없이 한 번 실행해 주세요.")
	}
	return cfg
}

func orDash(s string) string {
	if s == "" {
		return "이름 모름"
	}
	return s
}

func status() {
	cfg, err := loadConfig()
	if err != nil {
		fmt.Println("설치 안 됨")
		return
	}
	fmt.Println("연결 코드  :", cfg.Code)
	if cfg.Paired {
		fmt.Println("폰 연결    :", orDash(cfg.Device))
	} else {
		fmt.Println("폰 연결    : 아직 안 됨 (`nudge pair`)")
	}
	fmt.Printf("알림 기준  : %d초 이상 걸린 작업\n", cfg.MinSeconds)
	raw, _ := os.ReadFile(settingsPath())
	var sv any
	json.Unmarshal(raw, &sv)
	if isOurHook(sv) {
		fmt.Println("훅         : 등록됨")
	} else {
		fmt.Println("훅         : 없음 (실행 파일을 인자 없이 다시 실행하면 등록돼요)")
	}
	fmt.Println("중계 서버  :", relay())
	fmt.Println("실행 파일  :", binPath())
}

func usage() {
	fmt.Println(`Nudge for Claude Code 사용법
  nudge              설치하고 폰 연결 기다리기
  nudge code         연결 코드 보기
  nudge pair         폰 연결 다시 기다리기
  nudge test         폰으로 테스트 알림 보내기
  nudge stats [일수] 최근 통계 (기본 7일)
  nudge min <초>     이보다 짧은 작업은 폰에 보내지 않기 (기본 10)
  nudge status       설치 상태 보기
  nudge uninstall    훅 제거 (기록은 ~/.nudge 에 남아요)`)
}

func fatal(format string, a ...any) {
	fmt.Fprintf(os.Stderr, "오류: "+format+"\n", a...)
	pauseIfDoubleClicked()
	os.Exit(1)
}

var doubleClicked bool

// 윈도우에서 탐색기로 더블클릭해 실행하면 창이 바로 닫히지 않게 기다린다.
func pauseIfDoubleClicked() {
	if doubleClicked {
		fmt.Println()
		fmt.Print("Enter를 누르면 창이 닫혀요.")
		bufio.NewReader(os.Stdin).ReadString('\n')
	}
}

func main() {
	args := os.Args[1:]
	if len(args) == 0 {
		doubleClicked = runtime.GOOS == "windows"
		install()
		pauseIfDoubleClicked()
		return
	}
	switch args[0] {
	case "hook":
		if len(args) > 1 {
			runHook(args[1])
		}
	case "code":
		fmt.Println(mustConfig().Code)
	case "pair":
		cfg := mustConfig()
		cfg.Paired = false
		saveConfig(cfg)
		waitPair(cfg)
	case "test":
		cfg := mustConfig()
		if err := publish(cfg.Code, Msg{Type: "test", Title: "테스트 알림", Body: "Nudge가 잘 연결돼 있어요."}); err != nil {
			fatal("보내지 못했어요: %v", err)
		}
		fmt.Println("테스트 알림을 보냈어요. 폰에 화면이 떴는지 확인해 보세요.")
	case "stats":
		days := 7
		if len(args) > 1 {
			if n, err := strconv.Atoi(args[1]); err == nil && n > 0 {
				days = n
			}
		}
		stats(days)
	case "min":
		cfg := mustConfig()
		if len(args) < 2 {
			fmt.Printf("지금은 %d초 이상 걸린 작업만 알려요.\n", cfg.MinSeconds)
			return
		}
		n, err := strconv.Atoi(args[1])
		if err != nil || n < 0 {
			fatal("초 단위 숫자를 넣어 주세요. 예: nudge min 60")
		}
		cfg.MinSeconds = n
		saveConfig(cfg)
		fmt.Printf("이제 %d초 이상 걸린 작업만 알려요.\n", n)
	case "status":
		status()
	case "uninstall":
		if err := patchSettings(false); err != nil {
			fatal("%v", err)
		}
		fmt.Println("훅을 뺐어요. 기록과 설정은", dataDir(), "에 남아 있어요.")
	case "help", "-h", "--help":
		usage()
	default:
		usage()
		os.Exit(2)
	}
}

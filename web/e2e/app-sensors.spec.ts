import { expect, test } from '@playwright/test';
import { toJavaScript, toPython } from '../src/features/workshop/codeView';
import { AppRuntime, type Host } from '../src/features/workshop/interpreter';
import { COMPONENT_DEFS, EMPTY_PROJECT, SENSOR_TYPES, addComponent, checkBlocks, usesSensors, type ComponentType, type Project, type Stmt, type TopBlock } from '../src/features/workshop/model';
import { StepDetector, accelerationOf, orientationOf } from '../src/features/workshop/sensors';

// Nhóm 11, K9a: cảm biến của Xưởng App. Thuần TypeScript, không cần trình duyệt, máy thật hay api.

const setLabel = (component: string, prop: string): Stmt => ({ type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'get_prop', component, prop } });
const event = (component: string, name: string, body: Stmt[]): TopBlock => ({ type: 'event', component, event: name, body });

function projectWith(types: ComponentType[], blocks: TopBlock[]): Project {
  let project: Project = addComponent(EMPTY_PROJECT, 'Label', null).project;
  for (const type of types) project = addComponent(project, type, null).project;
  return { ...project, blocks };
}

type Calls = { pedometer: string[]; scan: string[]; listen: string[] };
function run(project: Project) {
  const errors: string[] = [];
  const calls: Calls = { pedometer: [], scan: [], listen: [] };
  const host: Host = {
    onChange: () => undefined,
    onError: (m) => errors.push(m),
    playSound: () => undefined,
    stopSound: () => undefined,
    showAlert: () => undefined,
    showChoose: () => undefined,
    speak: () => undefined,
    stopSpeaking: () => undefined,
    sensors: { pedometer: (a) => calls.pedometer.push(a), scan: (id) => calls.scan.push(id), listen: (id) => calls.listen.push(id) },
  };
  const runtime = new AppRuntime(project, host);
  runtime.start();
  return { runtime, errors, calls, label: () => runtime.get('Label1', 'Text') };
}

test('cảm biến là thành phần ẩn có giá trị chỉ-chạy; SENSOR_TYPES khớp danh sách của api', () => {
  expect([...SENSOR_TYPES].sort()).toEqual(['AccelerometerSensor', 'BarcodeScanner', 'LocationSensor', 'OrientationSensor', 'Pedometer', 'SpeechRecognizer']);
  for (const type of SENSOR_TYPES) expect(COMPONENT_DEFS[type].hidden).toBe(true);
  expect(usesSensors(projectWith(['Timer'], []).design.components)).toBe(false);
  expect(usesSensors(projectWith(['Pedometer'], []).design.components)).toBe(true);
  // Giá trị đọc từ máy không được lưu trong thiết kế (chữ quét hay nói ra có thể là tên, số điện thoại).
  for (const name of ['XAccel', 'Azimuth', 'SimpleSteps', 'Latitude', 'Result']) {
    const owner = SENSOR_TYPES.find((type) => COMPONENT_DEFS[type].props.some((p) => p.name === name))!;
    expect(COMPONENT_DEFS[owner].props.find((p) => p.name === name)!.runtime).toBe(true);
  }
});

test('gia tốc và hướng: giá trị làm tròn, sự kiện gọi, đọc được bằng khối; tắt Enabled thì im', () => {
  const project = projectWith(['AccelerometerSensor', 'OrientationSensor'], [
    event('AccelerometerSensor1', 'AccelerationChanged', [setLabel('AccelerometerSensor1', 'XAccel')]),
    event('OrientationSensor1', 'OrientationChanged', [setLabel('OrientationSensor1', 'Azimuth')]),
  ]);
  const { runtime, errors, label } = run(project);
  runtime.feedSensor('AccelerometerSensor', { XAccel: 3.14159, YAccel: 0, ZAccel: 9.81 });
  expect(label()).toBe('3.1');
  runtime.feedSensor('OrientationSensor', { Azimuth: 89.6, Pitch: 10, Roll: -5 });
  expect(label()).toBe('90');
  // Một khối (hay lần chạy) tắt cảm biến thì nó ngừng báo: thuộc tính Enabled là thuộc tính thường.
  runtime.props.get('AccelerometerSensor1')!.Enabled = false;
  runtime.feedSensor('AccelerometerSensor', { XAccel: 7, YAccel: 0, ZAccel: 0 });
  expect(runtime.get('AccelerometerSensor1', 'XAccel')).toBe(3.1);
  expect(errors).toEqual([]);
});

test('Pedometer: Start, Stop, Reset báo cho host; Reset đưa số bước về 0; BarcodeScanner và SpeechRecognizer chờ kết quả rồi gọi sự kiện', () => {
  const project = projectWith(['Pedometer', 'BarcodeScanner', 'SpeechRecognizer'], [
    event('Screen1', 'Initialize', [
      { type: 'call', component: 'Pedometer1', method: 'Start' },
      { type: 'call', component: 'BarcodeScanner1', method: 'DoScan' },
      { type: 'call', component: 'SpeechRecognizer1', method: 'GetText' },
    ]),
    event('BarcodeScanner1', 'AfterScan', [setLabel('BarcodeScanner1', 'Result')]),
    event('SpeechRecognizer1', 'AfterGettingText', [setLabel('SpeechRecognizer1', 'Result')]),
  ]);
  const { runtime, errors, calls, label } = run(project);
  expect(calls).toEqual({ pedometer: ['start'], scan: ['BarcodeScanner1'], listen: ['SpeechRecognizer1'] });
  runtime.feedSensor('Pedometer', { SimpleSteps: 12 });
  expect(runtime.get('Pedometer1', 'SimpleSteps')).toBe(12);
  runtime.deliverText('BarcodeScanner1', 'MÃ-123');
  expect(label()).toBe('MÃ-123');
  runtime.deliverText('SpeechRecognizer1', 'xin chào');
  expect(label()).toBe('xin chào');
  // Chữ quá dài bị cắt (chữ ở bộ nhớ, không lưu), id lạ bị bỏ không lỗi.
  runtime.deliverText('BarcodeScanner1', 'x'.repeat(900));
  expect(String(label()).length).toBe(500);
  runtime.deliverText('Nope', 'a');
  expect(errors).toEqual([]);
});

test('lệnh cảm biến không có host thì không làm gì (Studio, test); Pedometer.Reset đặt lại số bước', () => {
  const project = projectWith(['Pedometer'], [event('Screen1', 'Initialize', [{ type: 'call', component: 'Pedometer1', method: 'Reset' }])]);
  const errors: string[] = [];
  const runtime = new AppRuntime(project, { onChange: () => undefined, onError: (m) => errors.push(m), playSound: () => undefined, stopSound: () => undefined, showAlert: () => undefined, showChoose: () => undefined, speak: () => undefined, stopSpeaking: () => undefined });
  runtime.feedSensor('Pedometer', { SimpleSteps: 5 });
  runtime.start();
  expect(errors).toEqual([]);
  expect(runtime.get('Pedometer1', 'SimpleSteps')).toBe(0);
});

test('khối đọc giá trị cảm biến không báo lỗi, và Xem code ra mã cho sự kiện cảm biến', () => {
  const ok = projectWith(['BarcodeScanner'], [event('BarcodeScanner1', 'AfterScan', [setLabel('BarcodeScanner1', 'Result')])]);
  expect(checkBlocks(ok).errors).toBe(0);
  expect(toJavaScript(ok)).toContain('BarcodeScanner1.on("AfterScan"');
  expect(toPython(ok)).toContain('@BarcodeScanner1.on("AfterScan")');
});

test('StepDetector: đếm khi độ lớn vượt ngưỡng đi lên, không đếm hai lần trong một nhịp hay trong 350 ms', () => {
  const d = new StepDetector();
  const high = StepDetector.THRESHOLD + 3;
  expect(d.feed(9.8, 0)).toBe(false);
  expect(d.feed(high, 1000)).toBe(true);
  expect(d.feed(high + 1, 1050)).toBe(false); // vẫn cùng một nhịp
  expect(d.feed(9.8, 1100)).toBe(false);
  expect(d.feed(high, 1200)).toBe(false); // quá sát bước trước
  expect(d.feed(9.8, 1300)).toBe(false);
  expect(d.feed(high, 1500)).toBe(true);
  // Dao động quanh ngưỡng không đếm nhiều lần.
  const e = new StepDetector();
  expect(e.feed(StepDetector.THRESHOLD + 0.5, 0)).toBe(true);
  expect(e.feed(StepDetector.THRESHOLD - 0.3, 500)).toBe(false);
  expect(e.feed(StepDetector.THRESHOLD + 0.5, 1000)).toBe(false);
  expect(e.feed(Number.NaN, 2000)).toBe(false);
});

test('hướng máy và gia tốc: iOS đảo dấu gia tốc, la bàn iOS dùng webkitCompassHeading, Android đảo alpha; thiếu số liệu là null', () => {
  expect(accelerationOf({ x: 1, y: -2, z: 9.8 }, false)).toEqual({ XAccel: 1, YAccel: -2, ZAccel: 9.8 });
  expect(accelerationOf({ x: 1, y: -2, z: 9.8 }, true)).toEqual({ XAccel: -1, YAccel: 2, ZAccel: -9.8 });
  expect(accelerationOf({ x: null, y: 0, z: 0 }, false)).toBeNull();
  expect(accelerationOf(null, false)).toBeNull();
  expect(orientationOf({ alpha: 90, beta: 5, gamma: -3 })).toEqual({ Azimuth: 270, Pitch: 5, Roll: -3 });
  expect(orientationOf({ alpha: 0, beta: 5, gamma: -3 })).toEqual({ Azimuth: 0, Pitch: 5, Roll: -3 });
  expect(orientationOf({ alpha: 90, beta: 5, gamma: -3, webkitCompassHeading: 45 })!.Azimuth).toBe(45);
  expect(orientationOf({ alpha: 10, beta: null, gamma: null })).toBeNull();
});

// Offline DOM harness for the exact WebView signup script. No external network or real credentials.
const fs = require('fs');
const vm = require('vm');
const assert = require('assert');
const source = fs.readFileSync('app/src/main/java/com/xflow/app/webview/FacebookSignupAssist.kt', 'utf8');
const start = source.indexOf('return """', source.indexOf('internal fun buildFillScript'));
const end = source.indexOf('""".trimIndent()', start);
assert(start >= 0 && end > start, 'signup script not found');
const template = source.slice(start + 'return """'.length, end);
const data = {first:'Jane', last:'Doe', email:'test@example.invalid', password:'test"pw', otp:'123456'};


function execute(host, path, challenge = false, options = {}) {
  const script = template.replace('$data', JSON.stringify({...data, otp: options.omitOtp ? '' : data.otp, continueAfterFill: !!options.continueAfterFill}));
  class Input {
    constructor() { this._value = ''; this.events = []; this.disabled = false; this.readOnly = false; this.type = 'text'; }
    set value(value) { this._value = value; }
    get value() { return this._value; }
    getClientRects() { return [1]; }
    dispatchEvent(event) { this.events.push(event.type); }
  }
  const names = ['firstname', 'lastname', 'reg_email__', 'reg_passwd__', 'confirmation_code'];
  const fields = Object.fromEntries(names.map(name => [name, new Input()]));
  let clickCount = 0;
  const makeButton = () => ({disabled:false, innerText:'Next', getClientRects:() => [1], click:() => { clickCount++; }});
  const buttons = Array.from({length: options.buttonCount ?? 1}, makeButton);
  const form = {
    checkValidity() { return !options.missingRequired; },
    querySelectorAll() { return buttons; },
  };
  Object.values(fields).forEach(field => { field.form = form; });
  const document = {
    querySelector() { return challenge ? {} : null; },
    querySelectorAll(selector) {
      if (selector.includes(',') && selector.includes('confirmation_code')) return [fields.confirmation_code];
      const match = selector.match(/input\[name="([^"\]]+)"\]/);
      return match && fields[match[1]] ? [fields[match[1]]] : [];
    },
  };
  const context = {
    location: {protocol:'https:', hostname:host, pathname:path}, document, HTMLInputElement:Input,
    Event: class { constructor(type) { this.type = type; } },
  };
  const result = JSON.parse(vm.runInNewContext(script, context));
  const secondResult = options.repeat ? JSON.parse(vm.runInNewContext(script, context)) : null;
  return {result, secondResult, fields, clickCount};
}
const valid = execute('m.facebook.com', '/reg/');
assert.strictEqual(valid.result.status, 'filled');
assert.deepStrictEqual(Object.keys(data).sort(), Array.from(valid.result.fields).sort());
assert.strictEqual(valid.fields.reg_passwd__.value, data.password);
assert.deepStrictEqual(valid.fields.confirmation_code.events, ['input', 'change']);
for (const [host,path] of [['facebook.com.evil.invalid','/reg/'], ['m.facebook.com','/login/'], ['evil.invalid','/reg/']]) {
  const blocked = execute(host, path);
  assert.strictEqual(blocked.result.status, 'blocked');
  assert(Object.values(blocked.fields).every(field => field.value === ''));
}
const continued = execute('m.facebook.com', '/reg/', false, {continueAfterFill:true, repeat:true});
assert.strictEqual(continued.result.status, 'continued');
assert.strictEqual(continued.clickCount, 1);
assert.strictEqual(continued.secondResult.status, 'already_continued');
const waitingForOtp = execute('m.facebook.com', '/reg/', false, {continueAfterFill:true, omitOtp:true});
assert.strictEqual(waitingForOtp.result.status, 'otp_required');
assert.strictEqual(waitingForOtp.clickCount, 0);
for (const options of [{buttonCount: 2}, {buttonCount: 0}, {missingRequired: true}]) {
  const ambiguous = execute('m.facebook.com', '/reg/', false, {...options, continueAfterFill:true});
  assert.strictEqual(ambiguous.result.status, 'manual_required');
  assert.strictEqual(ambiguous.clickCount, 0);
}
const challenged = execute('m.facebook.com', '/reg/', true, {continueAfterFill:true});
assert.strictEqual(challenged.result.status, 'challenge');
assert(Object.values(challenged.fields).every(field => field.value === ''));
console.log('Facebook signup script: synthetic fill, domain/path, and challenge checks passed.');

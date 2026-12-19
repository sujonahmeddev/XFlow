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
const script = template.replace('$data', JSON.stringify(data));

function execute(host, path, challenge = false) {
  class Input {
    constructor() { this._value = ''; this.events = []; this.disabled = false; this.readOnly = false; this.type = 'text'; }
    set value(value) { this._value = value; }
    get value() { return this._value; }
    getClientRects() { return [1]; }
    dispatchEvent(event) { this.events.push(event.type); }
  }
  const names = ['firstname', 'lastname', 'reg_email__', 'reg_passwd__', 'confirmation_code'];
  const fields = Object.fromEntries(names.map(name => [name, new Input()]));
  const document = {
    querySelector() { return challenge ? {} : null; },
    querySelectorAll(selector) {
      const match = selector.match(/input\[name="([^"\]]+)"\]/);
      return match && fields[match[1]] ? [fields[match[1]]] : [];
    },
  };
  const context = {
    location: {protocol:'https:', hostname:host, pathname:path}, document, HTMLInputElement:Input,
    Event: class { constructor(type) { this.type = type; } },
  };
  return {result:JSON.parse(vm.runInNewContext(script, context)), fields};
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
const challenged = execute('m.facebook.com', '/reg/', true);
assert.strictEqual(challenged.result.status, 'challenge');
assert(Object.values(challenged.fields).every(field => field.value === ''));
console.log('Facebook signup script: synthetic fill, domain/path, and challenge checks passed.');

"""Run against a disposable local database only."""
import json
import os
import subprocess
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from concurrent.futures import ThreadPoolExecutor
from uuid import uuid4

base = 'http://127.0.0.1:8080/api'
run = uuid4().hex

def call(path, status, token='', data=None, method=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    body = None if data is None else json.dumps(data).encode()
    try:
        response = urlopen(Request(base + path, body, headers, method=method), timeout=15)
    except HTTPError as error:
        response = error
    with response:
        print(response.status, path)
        if status is None:
            return response.status
        assert response.status == status, (path, status, response.status)
        return json.loads(response.read() or '{}')

def account(name, role):
    body = dict(name=name, email=name + run + '@example.org', password=uuid4().hex)
    path, actor = ('/auth/instructors', admin) if role == 'INSTRUCTOR' else ('/auth/register', '')
    created = call(path, 201, actor, body)
    assert created['user']['role'] == role
    assert ('token' in created) == (role == 'STUDENT')
    call(path, 409, actor, body)
    token = call('/auth/login', 200, data=body)['token']
    assert call('/auth/me', 200, token)['user']['role'] == role
    return token

from pathlib import Path

log = Path('server.log')
if log.exists():
    startup = log.read_text()
    assert 'Using generated security password' not in startup
    assert 'inMemoryUserDetailsManager' not in startup

for url in [base[:-4] + '/', base, base + '/', base + '/health']:
    with urlopen(url, timeout=15) as response:
        assert response.status == 200 and json.load(response)['status'] == 'ok'

assert call('/health', 200, 'invalid')['status'] == 'ok'
assert call('/courses', 401, 'invalid')['error']
with urlopen(Request(base + '/courses', method='OPTIONS', headers={
    'Origin': 'http://localhost:5173',
    'Access-Control-Request-Method': 'GET',
    'Access-Control-Request-Headers': 'Authorization',
}), timeout=15) as response:
    assert response.headers['Access-Control-Allow-Origin'] == 'http://localhost:5173'
call('/courses', 401)
call('/auth/me', 401, 'invalid')
call('/auth/register', 400, data=dict(name=' ', email='bad', password='abcdef', role='STUDENT'))
call('/auth/login', 401, data=dict(email='nobody@example.org', password='invalid'))
fixture = dict(name='Operator', email=run+'@example.org', password=uuid4().hex)
for role in ['INSTRUCTOR', 'ADMIN', 'instructor']:
    call('/auth/register', 400, data=dict(fixture, role=role))
call('/auth/instructors', 401, data=fixture)
assert call('/auth/register', 201, data=dict(fixture, role='STUDENT'))['user']['role'] == 'STUDENT'
assert os.environ['MONGODB_URI'] == 'mongodb://localhost:27017/course_ci'
subprocess.run(['docker', 'exec', os.environ['TEST_MONGO_CONTAINER'], 'mongosh', '--quiet',
                'course_ci', '--eval', 'db.users.updateOne({email:' + json.dumps(fixture['email']) +
                '}, {$set:{role:"ADMIN"}})'], check=True)
admin = call('/auth/login', 200, data=fixture)['token']
owner = account('owner', 'INSTRUCTOR')
other = account('other', 'INSTRUCTOR')
student = account('learner', 'STUDENT')
for actor in [student, owner]:
    call('/auth/instructors', 403, actor, fixture)
from datetime import datetime, timezone
import time
for _ in range(30):
    catalog = [c for c in call('/courses', 200, student)['courses'] if c['id'].startswith('CW27-')]
    if len(catalog) == 29:
        break
    time.sleep(1)
assert len(catalog) == len({c['title'] for c in catalog}) == 29
assert len({c['subject'] for c in catalog}) == 6
call('/courses/CW27-01/flashcard', 401)
call('/courses/unknown/flashcard', 404, student)
questions = set()
for item in catalog:
    key = item['id']
    card = call('/courses/' + key + '/flashcard', 200, student)
    assert card['code'] == key and card['answer'].strip() and card['answer'] != item['description']
    assert card['question'].endswith('?') and card['question'] not in questions
    questions.add(card['question'])
    if datetime.fromisoformat(item['startDate'].replace('Z', '+00:00')) <= datetime.now(timezone.utc):
        call('/enrollments', 400, student, dict(courseId=key))
        continue
    call('/enrollments', 201, student, dict(courseId=key))
    assert any(c['id']==key and c['enrolledCount']==1 for c in call('/courses', 200, student)['courses'])
    call('/enrollments/' + key, 200, student, method='DELETE')
print('Verified all 29 catalog courses')
course = dict(title='Algorithms', description='Graphs', startDate='2099-01-01T00:00:00Z')
for actor in (student, admin):
    call('/courses', 403, actor, course)
    call('/courses/instructor', 403, actor)
call('/courses', 400, owner, dict(course, startDate='yesterday'))
call('/courses', 400, owner, dict(course, title=' '))
old = call('/courses', 201, owner, dict(course, startDate='2000-01-01T00:00:00Z'))['course']['id']
call('/enrollments', 400, student, dict(courseId=old))
cid = call('/courses', 201, owner, course)['course']['id']
path = '/courses/' + cid
assert call(path + '/flashcard', 200, owner)['answer'] == course['description']
for token in [other, student, admin]:
    call(path + '/enrollments', 403, token)
    call(path, 403, token, method='DELETE')
    call(path, 403, token, dict(description='No'), 'PATCH')
call(path, 200, owner, dict(description='Trees'), 'PATCH')
assert any(c['description']=='Trees' for c in call('/courses', 200, student)['courses'])
assert len(call('/courses/instructor', 200, owner)['courses']) == 2
for actor in (owner, admin):
    call('/enrollments', 403, actor, dict(courseId=cid))
with ThreadPoolExecutor(2) as pool:
    results = pool.map(lambda _: call('/enrollments', None, student, dict(courseId=cid)), range(2))
    assert sorted(results) == [201, 409]
assert call('/enrollments/my', 200, student)['enrollments'][0]['courseId'] == cid
assert len(call(path + '/enrollments', 200, owner)['students']) == 1
call(path, 409, owner, method='DELETE')
call('/enrollments/' + cid, 200, student, method='DELETE')
assert not call('/enrollments/my', 200, student)['enrollments']
call(path, 200, owner, method='DELETE')
call('/enrollments', 404, student, dict(courseId=cid))
call('/courses/' + old, 200, owner, method='DELETE')
print('Enrollment API checks passed')

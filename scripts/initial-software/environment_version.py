"""Canonical environment versions: YYMMDD or YYMMDD-N, ordered by date and suffix."""
import datetime
import re


def version_key(value):
    if not isinstance(value, str) or not re.fullmatch(r'[0-9]{6}(?:-[1-9][0-9]*)?', value):
        raise ValueError('Environment version must be YYMMDD or YYMMDD-N')
    date, _, suffix = value.partition('-')
    day = datetime.date(2000 + int(date[:2]), int(date[2:4]), int(date[4:]))
    return day, int(suffix) if suffix else 0


def compare_versions(left, right):
    a, b = version_key(left), version_key(right)
    return (a > b) - (a < b)


def patch_version(identity):
    version = identity.removeprefix('wine-')
    version_key(version)
    return version

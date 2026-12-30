import pytest

from fishid.species_list import load


def test_csv_saved_by_excel_with_bom(tmp_path):
    p = tmp_path / "s.csv"
    p.write_text("scientific_name,zh_tw_name,observations\nA a,甲,3\n", encoding="utf-8-sig")
    assert [(s.scientific_name, s.zh_tw_name) for s in load(str(p))] == [("A a", "甲")]


def test_empty_list_is_an_error(tmp_path):
    p = tmp_path / "s.csv"
    p.write_text("name\nA a\n", encoding="utf-8")
    with pytest.raises(ValueError):
        load(str(p))
